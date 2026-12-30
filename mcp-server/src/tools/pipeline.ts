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
import { pageSchema, paging, pickDefined, requireText } from "./common.js";
import type { ToolContext } from "./types.js";

export function registerPipelineTools(server: McpServer, ctx: ToolContext): void {
  server.registerTool(
    "jpom_pipelines",
    {
      title: "Jpom pipelines",
      description:
        "List the pipelines of the current workspace, paginated. Pipeline ids from this list are used by jpom_pipeline_get and jpom_pipeline_runs.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { ...pageSchema },
    },
    async (args) =>
      safeToolCall(async () => {
        const response = await ctx.client.postForm("/pipeline/list", paging(args.page, args.limit));
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_pipeline_get",
    {
      title: "Jpom pipeline detail",
      description: "Get one pipeline definition by id (sources, stages, hooks and run options).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { id: z.string().min(1).describe("Pipeline id (from jpom_pipelines).") },
    },
    async (args) =>
      safeToolCall(async () => {
        const id = requireText("id", args.id);
        const response = await ctx.client.postForm("/pipeline/get", { id });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_pipeline_groups",
    {
      title: "Jpom pipeline groups",
      description: "List the pipeline group names of the current workspace.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: {},
    },
    async () =>
      safeToolCall(async () => {
        const response = await ctx.client.get("/pipeline/list_group_all");
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_pipeline_runs",
    {
      title: "Jpom pipeline run history",
      description: "List run records of one pipeline (status, trigger type, duration, run number), paginated newest first.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: {
        pipelineId: z.string().min(1).describe("Pipeline id (from jpom_pipelines)."),
        ...pageSchema,
      },
    },
    async (args) =>
      safeToolCall(async () => {
        const pipelineId = requireText("pipelineId", args.pipelineId);
        const response = await ctx.client.postForm("/pipeline/run/list", {
          pipelineId,
          ...paging(args.page, args.limit),
        });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_pipeline_run_stages",
    {
      title: "Jpom pipeline run stages",
      description: "List the stages of a pipeline run (stage id, status, timing and log byte range availability).",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: { runId: z.string().min(1).describe("Pipeline run record id (from jpom_pipeline_runs).") },
    },
    async (args) =>
      safeToolCall(async () => {
        const runId = requireText("runId", args.runId);
        const response = await ctx.client.postForm("/pipeline/run/stage-list", { runId });
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );

  server.registerTool(
    "jpom_pipeline_run_log",
    {
      title: "Jpom pipeline run log",
      description:
        "Read a bounded page of a pipeline run log. Use stageId to read one stage, byte as the byte cursor for continuation, or line (1-based) for the legacy line paging. Prefer stageId/byte over re-reading from the beginning.",
      annotations: { readOnlyHint: true, openWorldHint: false },
      inputSchema: {
        runId: z.string().min(1).describe("Pipeline run record id (from jpom_pipeline_runs)."),
        line: z.number().int().min(1).optional().describe("Start line (1-based) for legacy line paging."),
        stageId: z.string().optional().describe("Optional stage id to read only that stage (from jpom_pipeline_run_stages)."),
        byte: z.number().int().min(0).optional().describe("Optional byte cursor for continuation (returned as nextByte)."),
      },
    },
    async (args) =>
      safeToolCall(async () => {
        const runId = requireText("runId", args.runId);
        const form = pickDefined(
          { runId, line: args.line, stageId: args.stageId, byte: args.byte },
          ["runId", "line", "stageId", "byte"],
        );
        const response = await ctx.client.postForm("/pipeline/run/log", form);
        return jsonResult(response.data, { maxChars: ctx.maxChars });
      }),
  );
}
