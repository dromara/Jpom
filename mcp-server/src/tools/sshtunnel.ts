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
import { z } from "zod";
import { jsonResult, safeToolCall } from "../result.js";
import { pageSchema, paging, requireText } from "./common.js";
import type { ToolContext } from "./types.js";

export function registerSshTunnelTools(server: McpServer, ctx: ToolContext): void {
  server.registerTool(
    "jpom_ssh_tunnels",
    {
      title: "Jpom SSH tunnels",
      description: "List SSH tunnels of the current workspace, paginated. Tunnel ids are used by jpom_ssh_tunnel_get and jpom_ssh_tunnel_status.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { ...pageSchema },
    },
    async (args) =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/node/ssh-tunnel/list", paging(args.page, args.limit));
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_ssh_tunnel_get",
    {
      title: "Jpom SSH tunnel detail",
      description: "Get one SSH tunnel by id (listen port, target and tunnel options).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { id: z.string().min(1).describe("SSH tunnel id (from jpom_ssh_tunnels).") },
    },
    async (args) =>
      safeToolCall(async () => {
        const id = requireText("id", args.id);
        const response = await ctx.client.postForm("/node/ssh-tunnel/item", { id });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_ssh_tunnel_status",
    {
      title: "Jpom SSH tunnel status",
      description: "Return the live status of one SSH tunnel (running state, message and listen port).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { id: z.string().min(1).describe("SSH tunnel id (from jpom_ssh_tunnels).") },
    },
    async (args) =>
      safeToolCall(async () => {
        const id = requireText("id", args.id);
        const response = await ctx.client.postForm("/node/ssh-tunnel/status", { id });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_ssh_tunnel_groups",
    {
      title: "Jpom SSH tunnel groups",
      description: "List the SSH tunnel group names of the current workspace.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: {},
    },
    async () =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/node/ssh-tunnel/list-group", {});
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );
}
