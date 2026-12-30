/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
import type { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import type { CallToolResult } from "@modelcontextprotocol/sdk/types.js";
import { z } from "zod";
import { errorResult, jsonResult, safeToolCall } from "../result.js";
import { pickDefined } from "./common.js";
import type { ToolContext } from "./types.js";

/**
 * Write tools mutate Jpom server state (builds, running projects, processes, online upgrade)
 * and are therefore destructive and disabled unless JPOM_READ_ONLY=false.
 */
const WRITE_ANNOTATIONS = { readOnlyHint: false, destructiveHint: true };

function writeDisabled(tool: string, action: string): CallToolResult {
  return errorResult(
    `Refused: ${tool} (${action}) is a write tool and JPOM_READ_ONLY is enabled (the default). ` +
      "Set JPOM_READ_ONLY=false in the MCP server environment and restart the server to allow write operations. No request was sent.",
  );
}

export function registerWriteTools(server: McpServer, ctx: ToolContext): void {
  server.registerTool(
    "jpom_build_start",
    {
      title: "Start a Jpom build",
      description:
        "Trigger a Jpom build for a build configuration. WRITE operation: refused unless JPOM_READ_ONLY=false. " +
        "Optionally build a different branch and attach a remark. Returns the created build record (buildId).",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        id: z.string().min(1).describe("Build configuration id (see jpom_builds)."),
        branchName: z
          .string()
          .optional()
          .describe("Git branch to build; defaults to the branch configured for this build."),
        buildRemark: z.string().optional().describe("Remark stored on this build record."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_build_start", "build.start");
      return safeToolCall(async () => {
        const form = pickDefined(
          { id: args.id, branchName: args.branchName, buildRemark: args.buildRemark },
          ["id", "branchName", "buildRemark"],
        );
        const response = await ctx.client.postForm("/build/manage/start", form);
        return jsonResult(
          { ok: true, action: "build.start", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_build_cancel",
    {
      title: "Cancel a Jpom build",
      description:
        "Cancel a running Jpom build by build configuration id. WRITE operation: refused unless JPOM_READ_ONLY=false.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        id: z.string().min(1).describe("Build configuration id (see jpom_builds)."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_build_cancel", "build.cancel");
      return safeToolCall(async () => {
        const form = { id: args.id };
        const response = await ctx.client.postForm("/build/manage/cancel", form);
        return jsonResult(
          { ok: true, action: "build.cancel", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_build_rerelease",
    {
      title: "Re-release a Jpom build",
      description:
        "Re-run/re-release a previous Jpom build history record (logId) with the same build parameters. " +
        "WRITE operation: refused unless JPOM_READ_ONLY=false.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        logId: z.string().min(1).describe("Build history record id (logId) from jpom_build_history."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_build_rerelease", "build.rerelease");
      return safeToolCall(async () => {
        const form = { logId: args.logId };
        const response = await ctx.client.postForm("/build/manage/reRelease", form);
        return jsonResult(
          { ok: true, action: "build.rerelease", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_project_operate",
    {
      title: "Operate a Jpom project",
      description:
        "Start, stop or restart a Jpom project on a node (opt = start|stop|restart). WRITE operation: refused unless " +
        "JPOM_READ_ONLY=false. Stopping or restarting interrupts the running project.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        nodeId: z.string().min(1).describe("Jpom node id that owns the project (see jpom_nodes)."),
        id: z.string().min(1).describe("Jpom project id."),
        opt: z.enum(["start", "stop", "restart"]).describe("Operation to perform: start, stop or restart."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_project_operate", "project.operate");
      return safeToolCall(async () => {
        const form = { nodeId: args.nodeId, id: args.id, opt: args.opt };
        const response = await ctx.client.postForm("/node/manage/operate", form);
        return jsonResult(
          { ok: true, action: "project.operate", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_node_kill_pid",
    {
      title: "Kill a process on a Jpom node",
      description:
        "Kill a process by pid on a Jpom node. DESTRUCTIVE WRITE operation: refused unless JPOM_READ_ONLY=false. " +
        "Killing the wrong pid can take down unrelated services; verify the pid first.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        nodeId: z.string().min(1).describe("Jpom node id (see jpom_nodes)."),
        pid: z.string().min(1).describe("Process id (pid) on the node, e.g. from jpom_node_processes."),
        machineId: z.string().optional().describe("Optional machine id when the process runs on a machine asset."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_node_kill_pid", "node.kill-pid");
      return safeToolCall(async () => {
        const form = pickDefined(
          { nodeId: args.nodeId, pid: args.pid, machineId: args.machineId },
          ["nodeId", "pid", "machineId"],
        );
        const response = await ctx.client.postForm("/node/kill.json", form);
        return jsonResult(
          { ok: true, action: "node.kill-pid", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_system_upgrade",
    {
      title: "Trigger a Jpom online upgrade",
      description:
        "Trigger the Jpom server (or a node agent when machineId is given) online upgrade to the latest version. " +
        "HIGH RISK WRITE operation: refused unless JPOM_READ_ONLY=false. The server may restart and interrupt running tasks.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        machineId: z
          .string()
          .optional()
          .describe("Optional machine id; when omitted the Jpom server itself is upgraded."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_system_upgrade", "system.upgrade");
      return safeToolCall(async () => {
        const query = pickDefined({ machineId: args.machineId }, ["machineId"]);
        const response = await ctx.client.get("/system/remote_upgrade.json", query);
        return jsonResult(
          { ok: true, action: "system.upgrade", target: query, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_pipeline_run",
    {
      title: "Run a Jpom pipeline",
      description:
        "Start a Jpom pipeline run. WRITE operation: refused unless JPOM_READ_ONLY=false. Returns the created run record id.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        id: z.string().min(1).describe("Pipeline id (see jpom_pipelines)."),
        remark: z.string().optional().describe("Remark stored on this run record."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_pipeline_run", "pipeline.run");
      return safeToolCall(async () => {
        const form = pickDefined({ id: args.id, remark: args.remark }, ["id", "remark"]);
        const response = await ctx.client.postForm("/pipeline/run", form);
        return jsonResult(
          { ok: true, action: "pipeline.run", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_pipeline_cancel",
    {
      title: "Cancel a Jpom pipeline run",
      description:
        "Cancel the running instance of a Jpom pipeline. WRITE operation: refused unless JPOM_READ_ONLY=false.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: { id: z.string().min(1).describe("Pipeline id (see jpom_pipelines).") },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_pipeline_cancel", "pipeline.cancel");
      return safeToolCall(async () => {
        const form = { id: args.id };
        const response = await ctx.client.postForm("/pipeline/cancel", form);
        return jsonResult(
          { ok: true, action: "pipeline.cancel", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_ssh_project_operate",
    {
      title: "Operate a Jpom SSH project",
      description:
        "Start, stop, restart or reload a Jpom SSH project (opt = start|stop|restart|reload). WRITE operation: refused unless " +
        "JPOM_READ_ONLY=false. Stopping or restarting interrupts the running project.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        id: z.string().min(1).describe("SSH project id (see jpom_ssh_projects)."),
        opt: z.enum(["start", "stop", "restart", "reload"]).describe("Operation: start, stop, restart or reload."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_ssh_project_operate", "ssh-project.operate");
      return safeToolCall(async () => {
        const form = { id: args.id, opt: args.opt };
        const response = await ctx.client.postForm("/node/ssh-project/operate", form);
        return jsonResult(
          { ok: true, action: "ssh-project.operate", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_ssh_tunnel_operate",
    {
      title: "Operate a Jpom SSH tunnel",
      description:
        "Start, stop or restart a Jpom SSH tunnel (opt = start|stop|restart). WRITE operation: refused unless JPOM_READ_ONLY=false.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        id: z.string().min(1).describe("SSH tunnel id (see jpom_ssh_tunnels)."),
        opt: z.enum(["start", "stop", "restart"]).describe("Operation: start, stop or restart."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_ssh_tunnel_operate", "ssh-tunnel.operate");
      return safeToolCall(async () => {
        const form = { id: args.id, opt: args.opt };
        const response = await ctx.client.postForm("/node/ssh-tunnel/operate", form);
        return jsonResult(
          { ok: true, action: "ssh-tunnel.operate", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_ip_region_save_config",
    {
      title: "Save IP geolocation database configuration",
      description:
        "Save the IP geolocation database auto-update configuration (enable/disable, interval in days, IPv4/IPv6 download URLs). " +
        "WRITE operation: refused unless JPOM_READ_ONLY=false. Omitted fields keep their current values.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {
        autoUpdate: z.boolean().optional().describe("Whether to update the database automatically."),
        updateIntervalDays: z
          .number()
          .int()
          .min(1)
          .max(365)
          .optional()
          .describe("Update interval in days (1-365)."),
        v4Url: z.string().optional().describe("Download URL of the IPv4 database; empty string clears it."),
        v6Url: z.string().optional().describe("Download URL of the IPv6 database; empty string clears it."),
      },
    },
    async (args) => {
      if (ctx.config.readOnly) return writeDisabled("jpom_ip_region_save_config", "ip-region.save-config");
      return safeToolCall(async () => {
        const form = pickDefined(
          {
            autoUpdate: args.autoUpdate,
            updateIntervalDays: args.updateIntervalDays,
            v4Url: args.v4Url,
            v6Url: args.v6Url,
          },
          ["autoUpdate", "updateIntervalDays", "v4Url", "v6Url"],
        );
        const response = await ctx.client.postForm("/system/ip-region/save-config", form);
        return jsonResult(
          { ok: true, action: "ip-region.save-config", target: form, response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );

  server.registerTool(
    "jpom_ip_region_update_now",
    {
      title: "Update the IP geolocation database now",
      description:
        "Start downloading and replacing the IP geolocation database files from the configured URLs immediately. " +
        "WRITE operation: refused unless JPOM_READ_ONLY=false.",
      annotations: WRITE_ANNOTATIONS,
      inputSchema: {},
    },
    async () => {
      if (ctx.config.readOnly) return writeDisabled("jpom_ip_region_update_now", "ip-region.update-now");
      return safeToolCall(async () => {
        const response = await ctx.client.postForm("/system/ip-region/update-now", {});
        return jsonResult(
          { ok: true, action: "ip-region.update-now", response: response.data },
          { maxChars: ctx.maxChars },
        );
      });
    },
  );
}
