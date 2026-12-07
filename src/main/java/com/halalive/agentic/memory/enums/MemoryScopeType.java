/*
 * Copyright 2023-2026 halalive.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.halalive.agentic.memory.enums;

/**
 * 记忆作用域。code 顺序 = 路径顺序 = 覆盖优先级（越大越具体）。
 * TEAM(3) 排在 USER(4) 之前，团队策略才能被组内用户继承。
 *
 * @author devon
 */
public enum MemoryScopeType implements MemoryCode {

    GLOBAL(1, "全局"),
    TENANT(2, "企业"),
    TEAM(3, "团队"),
    USER(4, "用户"),
    AGENT(5, "智能体"),
    WORKSPACE(6, "项目"),
    CUSTOMER(7, "客户"),
    CONTACT(8, "联系人"),
    TASK(9, "任务"),
    SESSION(10, "会话");

    private final int code;
    private final String cn;

    MemoryScopeType(int code, String cn) {
        this.code = code;
        this.cn = cn;
    }

    @Override
    public int code() {
        return code;
    }

    public String cn() {
        return cn;
    }

    /** 路径段 key：g/t/team/u/agent/ws/cust/contact/task/session。 */
    public String segment() {
        switch (this) {
            case GLOBAL: return "g";
            case TENANT: return "t";
            case TEAM: return "team";
            case USER: return "u";
            case AGENT: return "agent";
            case WORKSPACE: return "ws";
            case CUSTOMER: return "cust";
            case CONTACT: return "contact";
            case TASK: return "task";
            case SESSION: return "session";
            default: throw new IllegalStateException(name());
        }
    }
}
