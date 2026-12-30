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
import { jsonResult, safeToolCall } from "../result.js";
import { pageSchema, paging, pickDefined, workspaceSchema } from "./common.js";
import type { ToolContext } from "./types.js";

export function registerWhitelistTools(server: McpServer, ctx: ToolContext): void {
  server.registerTool(
    "jpom_whitelist_grants",
    {
      title: "Jpom asset grants",
      description:
        "List path/asset authorization grants of the current (or given) workspace, paginated. Grants control project paths, release paths, SSH/FTP directories and allowed suffixes.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { ...workspaceSchema, ...pageSchema },
    },
    async (args) =>
      safeToolCall(async () => {
        const form = pickDefined(
          { workspaceId: args.workspaceId, ...paging(args.page, args.limit) },
          ["workspaceId", "page", "limit"],
        );
        const response = await ctx.client.postForm("/system/assets/whitelist/list", form);
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_whitelist_matrix",
    {
      title: "Jpom authorization matrix",
      description: "Return the authorization matrix of a workspace (which machine/path usages are granted).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { ...workspaceSchema },
    },
    async (args) =>
      safeToolCall(async () => {
        const form = pickDefined({ workspaceId: args.workspaceId }, ["workspaceId"]);
        const response = await ctx.client.postForm("/system/assets/whitelist/matrix", form);
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_whitelist_channels",
    {
      title: "Jpom SSH/FTP channels",
      description: "List the SSH/FTP channels of a workspace together with their effective grants.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { ...workspaceSchema },
    },
    async (args) =>
      safeToolCall(async () => {
        const form = pickDefined({ workspaceId: args.workspaceId }, ["workspaceId"]);
        const response = await ctx.client.postForm("/system/assets/whitelist/channels", form);
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );
}
