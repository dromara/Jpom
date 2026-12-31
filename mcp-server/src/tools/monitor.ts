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
import { paging, pageSchema, requireText } from "./common.js";
import type { ToolContext } from "./types.js";

const MONITOR_TYPES = ["project", "http", "ssl", "port", "node"] as const;

export function registerMonitorTools(server: McpServer, ctx: ToolContext): void {
  server.registerTool(
    "jpom_monitors",
    {
      title: "Jpom monitors",
      description:
        "List Jpom monitoring configurations (project, HTTP, SSL certificate, port and node threshold monitors: name, monitor type, cycle, status and targets). Filter by monitor type; paginated (page 1, limit 20 by default; limit max 200).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: {
        monitorType: z
          .enum(MONITOR_TYPES)
          .optional()
          .describe("Monitor type to filter by: project, http, ssl, port or node."),
        ...pageSchema,
      },
    },
    async (args) =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/monitor/getMonitorList", {
          monitorType: args.monitorType,
          ...paging(args.page, args.limit),
        });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_monitor_logs",
    {
      title: "Jpom monitor notification logs",
      description:
        "List Jpom monitor notification (alarm) logs: notification title, content, monitor type, target and delivery status. Paginated (page 1, limit 20 by default; limit max 200).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { ...pageSchema },
    },
    async (args) =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/monitor/list_data.json", paging(args.page, args.limit));
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_monitor_check_logs",
    {
      title: "Jpom monitor check history",
      description:
        "List monitor check history records (one row per check: status, title, content and metrics). Filter by monitorId, monitorType, targetKey, status and time range; paginated (page 1, limit 20 by default; limit max 200).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: {
        monitorId: z.string().min(1).optional().describe("Monitor id to filter by."),
        monitorType: z
          .enum(MONITOR_TYPES)
          .optional()
          .describe("Monitor type to filter by (project covers monitors without a type)."),
        targetKey: z.string().min(1).optional().describe("Monitor target key to filter by."),
        status: z.number().int().min(0).max(1).optional().describe("Check status: 1 = ok, 0 = failed."),
        startTime: z.number().int().optional().describe("Start of the check time range (epoch milliseconds)."),
        endTime: z.number().int().optional().describe("End of the check time range (epoch milliseconds)."),
        ...pageSchema,
      },
    },
    async (args) =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/monitor/getMonitorCheckLog", {
          monitorId: args.monitorId,
          monitorType: args.monitorType,
          targetKey: args.targetKey,
          status: args.status,
          startTime: args.startTime,
          endTime: args.endTime,
          ...paging(args.page, args.limit),
        });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_monitor_check_chart",
    {
      title: "Jpom monitor check chart",
      description:
        "Get the monitor check history points used by the chart (ascending check time, at most 1000 points in the last N hours, default 24, max 168).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: {
        monitorId: z.string().min(1).describe("Monitor id."),
        targetKey: z.string().min(1).optional().describe("Monitor target key to filter by."),
        hours: z.number().int().min(1).max(168).optional().describe("How many hours back to look (default 24, max 168)."),
      },
    },
    async (args) =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/monitor/getMonitorCheckChart", {
          monitorId: requireText("monitorId", args.monitorId),
          targetKey: args.targetKey,
          hours: args.hours,
        });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );
}
