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

export function registerSshProjectTools(server: McpServer, ctx: ToolContext): void {
  server.registerTool(
    "jpom_ssh_projects",
    {
      title: "Jpom SSH projects",
      description:
        "List SSH projects (agent-less projects managed over SSH) of the current workspace, paginated. Project ids are used by jpom_ssh_project_get and jpom_ssh_project_status.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { ...pageSchema },
    },
    async (args) =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/node/ssh-project/list", paging(args.page, args.limit));
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_ssh_project_get",
    {
      title: "Jpom SSH project detail",
      description: "Get one SSH project by id (SSH asset, working directory and lifecycle YAML).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { id: z.string().min(1).describe("SSH project id (from jpom_ssh_projects).") },
    },
    async (args) =>
      safeToolCall(async () => {
        const id = requireText("id", args.id);
        const response = await ctx.client.postForm("/node/ssh-project/item", { id });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_ssh_project_status",
    {
      title: "Jpom SSH project status",
      description: "Refresh and return the live status of one SSH project (running state, pid and ports).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { id: z.string().min(1).describe("SSH project id (from jpom_ssh_projects).") },
    },
    async (args) =>
      safeToolCall(async () => {
        const id = requireText("id", args.id);
        const response = await ctx.client.postForm("/node/ssh-project/status", { id });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_ssh_project_logs",
    {
      title: "Jpom SSH project log files",
      description: "List the readable log files of one SSH project (console log and logs declared in its lifecycle YAML).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { id: z.string().min(1).describe("SSH project id (from jpom_ssh_projects).") },
    },
    async (args) =>
      safeToolCall(async () => {
        const id = requireText("id", args.id);
        const response = await ctx.client.postForm("/node/ssh-project/log-list", { id });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );
}
