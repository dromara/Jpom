//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package main

import (
	"context"
	"flag"
	"fmt"
	"net"
	"net/http"
	"os"
	"os/signal"
	"runtime"
	"runtime/debug"
	"syscall"
	"time"

	"github.com/dromara/Jpom/go-agent/internal/api"
	"github.com/dromara/Jpom/go-agent/internal/app"
	"github.com/dromara/Jpom/go-agent/internal/tunnel"
)

var (
	// version is injected at build time (-X main.version=2.x.y).
	version = "dev"
	// buildTime is injected at build time.
	buildTime = ""
)

func main() {
	var (
		confPath    string
		baseDir     string
		showVersion bool
	)
	flag.StringVar(&confPath, "conf", "", "path to application.yml (default: <base>/conf/application.yml)")
	flag.StringVar(&baseDir, "base", "", "base directory (default: auto detect from executable, or jpom.path)")
	flag.BoolVar(&showVersion, "version", false, "print version and exit")
	flag.Parse()

	if showVersion {
		fmt.Println(version)
		return
	}

	application, err := app.New(confPath, baseDir, version, buildTime)
	if err != nil {
		fmt.Fprintf(os.Stderr, "jpom agent start failed: %v\n", err)
		os.Exit(1)
	}
	defer application.Close()

	handler := api.RegisterAll(application)
	srv := &http.Server{
		Addr:              application.ListenAddr(),
		Handler:           handler,
		ReadHeaderTimeout: 30 * time.Second,
	}

	// 先成功监听再写 PID 文件（CONTRACT §4）：启停脚本以 bin/agent.pid 为准，
	// 只有服务真正可接受连接时才认为启动成功。
	listener, err := net.Listen("tcp", application.ListenAddr())
	if err != nil {
		application.Log().Error("jpom go agent listen failed", "listen", application.ListenAddr(), "error", err)
		os.Exit(1)
	}
	pidWritten := false
	if err := application.WritePidFile(); err != nil {
		application.Log().Warn("write pid file failed", "path", application.PidFilePath(), "error", err)
	} else {
		pidWritten = true
		application.Log().Info("pid file written", "path", application.PidFilePath(), "pid", application.Pid)
	}
	// 正常退出（SIGINT/SIGTERM/服务错误）时删除 PID 文件；自升级重启走
	// syscall.Exec（Unix）或 os.Exit(0)（Windows），不会执行该 defer。
	if pidWritten {
		defer application.RemovePidFile()
	}

	application.Log().Info("jpom go agent starting",
		"version", version, "base", application.BaseDir, "listen", application.ListenAddr())

	// 软内存上限（jpom.system.max-memory-bytes）。Go 没有 JVM 的 -Xmx，
	// 异常的大分配会直接向内核要内存并拖死整机；设置软限让运行时提前加大 GC。
	// 真正的边界在各读取入口（internal/textfile），本项只是兜底。
	if limit := application.Config.Jpom.System.MaxMemoryBytes; limit > 0 {
		debug.SetMemoryLimit(limit)
		application.Log().Info("go runtime memory limit applied", "bytes", limit)
	}

	errCh := make(chan error, 1)
	go func() {
		if err := srv.Serve(listener); err != nil && err != http.ErrServerClosed {
			errCh <- err
		}
	}()

	// 反向建连隧道：插件端主动连接服务端，服务端不需要能直连插件端端口
	var tunnelClient *tunnel.Client
	if settings := application.Config.Jpom.Tunnel; settings.Enabled() {
		timeout := time.Duration(settings.TimeoutSeconds) * time.Second
		if timeout <= 0 {
			timeout = 30 * time.Second
		}
		local := tunnel.LoopbackAddr(application.ListenAddr())
		client, tunnelErr := tunnel.New(tunnel.Options{
			ServerURL:           settings.ServerURL,
			MachineID:           settings.MachineID,
			Key:                 settings.Key,
			AgentVersion:        version,
			OS:                  application.OsName(),
			Arch:                runtime.GOARCH,
			LocalHTTPBase:       "http://" + local,
			LocalWSBase:         "ws://" + local,
			Authorize:           application.Auth.Authorize,
			UserAgent:           application.UserAgent(),
			AuthUser:            application.Auth.Name,
			AuthToken:           application.Auth.Authorize,
			MaxConcurrency:      settings.MaxConcurrency,
			MaxRequestBodyBytes: settings.MaxRequestBody(),
			Timeout:             timeout,
			Logger:              application.Log(),
		})
		if tunnelErr != nil {
			application.Log().Error("reverse tunnel disabled", "error", tunnelErr)
		} else {
			client.Start()
			tunnelClient = client
			pushCtx, pushCancel := context.WithCancel(context.Background())
			defer pushCancel()
			go runPushLoop(pushCtx, application, client, settings)
			application.Log().Info("reverse tunnel starting",
				"server", settings.ServerURL, "machine", settings.MachineID, "local", local)
		}
	}
	defer func() {
		if tunnelClient != nil {
			tunnelClient.Stop()
		}
	}()

	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	select {
	case sig := <-sigCh:
		application.Log().Info("shutdown signal received", "signal", sig.String())
	case err := <-errCh:
		application.Log().Error("http server exited", "error", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	if err := srv.Shutdown(ctx); err != nil {
		application.Log().Error("http server shutdown", "error", err)
	}
}
