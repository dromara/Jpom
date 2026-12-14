/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service;

import cn.keepbx.jpom.model.BaseIdModel;
import org.dromara.jpom.permission.MethodFeature;

/**
 * 带有触发器 token 相关实现服务
 *
 * @author bwcx_jzy
 * @since 2022/7/22
 */
public interface ITriggerToken {

    /**
     * 类型 名称
     *
     * @return 数据分类名称
     */
    String typeName();

    /**
     * 数据描述
     *
     * @return 描述
     */
    String getDataDesc();

    /**
     * 判断是否存在
     *
     * @param dataId 数据id
     * @return true 存在
     */
    boolean exists(String dataId);

    BaseIdModel getByKey(String keyValue);

    /**
     * 写回触发器 token
     * <p>
     * 供统一收口点 {@code TriggerUrlAssembler} 在生成/重置 token 后落库，避免每个入口自己拼更新实体。
     * 默认抛异常只是为了让漏实现的类型在开发期立刻暴露，生产代码里所有实现都必须覆盖。
     * </p>
     *
     * @param id           数据 ID
     * @param triggerToken 新 token
     */
    default void updateTriggerToken(String id, String triggerToken) {
        throw new UnsupportedOperationException("updateTriggerToken not implemented: " + this.typeName());
    }

    /**
     * 签发触发器地址所需的权限
     * <p>
     * 触发器地址本身是不需要登录的调用入口（token 即凭据），所以「谁有权造出这个地址」必须与「谁有权执行」一致：
     * 调用该地址会执行动作（跑命令、起停项目、跑流水线、备份）的功能一律要求 {@link MethodFeature#EXECUTE}；
     * 只读写数据、不执行动作的功能（文件存储、静态存储、工作空间环境变量）显式声明 {@link MethodFeature#NULL}。
     * </p>
     *
     * @return 签发所需的方法特性
     */
    default MethodFeature triggerIssueMethod() {
        return MethodFeature.EXECUTE;
    }

    /**
     * 触发器所属的工作空间
     * <p>
     * 执行端做「签发人权限仍然有效」的二次校验时需要知道数据归属；返回 {@code null} 表示系统级数据（如系统备份）。
     * </p>
     *
     * @param dataId 数据 ID
     * @return 工作空间 ID，系统级返回 null
     */
    default String triggerWorkspaceId(String dataId) {
        return null;
    }
}
