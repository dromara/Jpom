/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
import { machineListGroupWorkspaceSsh } from '@/api/system/assets-ssh'
import { machineListGroupWorkspaceFtp } from '@/api/system/assets-ftp'
import { machineListNode } from '@/api/system/assets-machine'
import { dockerListWorkspace } from '@/api/system/assets-docker'
import { getWorkSpaceListAll } from '@/api/workspace'

/**
 * 统一查询「某资产已分配到哪些工作空间」。
 * <p>
 * 四种资产的底层模型不同（SSH/FTP 是工作空间下的项目条目，机器是节点），但对外都归一成
 * {@code {workspaceId, workspaceName, objectId, objectName, raw}}，列表列与分配抽屉共用同一口径。
 * </p>
 *
 * @param {'ssh'|'ftp'|'machine'} type 资产类型
 * @param {String} id 资产 id
 * @returns {Promise<Array>} 分配关系
 */
export async function loadAssignments(type, id) {
  if (!id) {
    return []
  }
  if (type === 'ssh') {
    const res = await machineListGroupWorkspaceSsh({ id })
    return (res.data || [])
      .filter((item) => item.workspace)
      .map((item) => ({
        workspaceId: item.workspaceId || (item.workspace && (item.workspace.id || item.workspace.workspaceId)),
        workspaceName: (item.workspace && (item.workspace.name || item.workspace.id)) || item.workspaceId,
        objectId: item.id,
        objectName: item.name,
        kind: type,
        raw: item
      }))
  }
  if (type === 'ftp') {
    const res = await machineListGroupWorkspaceFtp({ id })
    return (res.data || [])
      .filter((item) => item.workspace)
      .map((item) => ({
        workspaceId: item.workspaceId || (item.workspace && (item.workspace.id || item.workspace.workspaceId)),
        workspaceName: (item.workspace && (item.workspace.name || item.workspace.id)) || item.workspaceId,
        objectId: item.id,
        objectName: item.name,
        kind: type,
        raw: item
      }))
  }
  if (type === 'docker') {
    const res = await dockerListWorkspace({ id })
    const data = (res && res.data) || {}
    const rows = []
    ;(data.dockerList || []).forEach((item) => {
      rows.push({
        workspaceId: item.workspaceId || (item.workspace && (item.workspace.id || item.workspace.workspaceId)),
        workspaceName: (item.workspace && (item.workspace.name || item.workspace.id)) || item.workspaceId,
        objectId: item.id,
        objectName: item.name || item.id,
        kind: 'docker',
        raw: item
      })
    })
    ;(data.swarmList || []).forEach((item) => {
      rows.push({
        workspaceId: item.workspaceId || (item.workspace && (item.workspace.id || item.workspace.workspaceId)),
        workspaceName: (item.workspace && (item.workspace.name || item.workspace.id)) || item.workspaceId,
        objectId: item.id,
        objectName: item.name || item.id,
        kind: 'swarm',
        raw: item
      })
    })
    return rows.filter((item) => item.workspaceId)
  }
  if (type === 'machine') {
    const [nodeRes, wsRes] = await Promise.all([machineListNode({ id }), getWorkSpaceListAll()])
    const wsMap = new Map(((wsRes && wsRes.data) || []).map((item) => [item.id, item.name]))
    return (nodeRes.data || []).map((node) => ({
      workspaceId: node.workspaceId,
      workspaceName: wsMap.get(node.workspaceId) || node.workspaceId,
      objectId: node.id,
      objectName: node.name,
      raw: node
    }))
  }
  return []
}

/**
 * 批量填充列表的「工作空间」列（按当前页行数并发查询）
 *
 * @param {'ssh'|'ftp'|'machine'} type 资产类型
 * @param {Array} rows 列表行
 * @returns {Promise<Object>} id -> 分配关系数组
 */
export async function loadAssignMap(type, rows) {
  const result = {}
  await Promise.all(
    (rows || []).map(async (row) => {
      try {
        result[row.id] = await loadAssignments(type, row.id)
      } catch (e) {
        result[row.id] = []
      }
    })
  )
  return result
}