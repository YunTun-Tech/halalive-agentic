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

package com.halalive.agentic.memory.spi;

import com.halalive.agentic.memory.enums.*;
import com.halalive.agentic.memory.model.*;

import java.util.Optional;

/**
 * L2 文档存储（对象存储）：存研究报告、决策记录、SOP 原文；L3 只存 URI + hash + 摘要。
 *
 * @author devon
 */
public interface MemoryDocumentStore {

    /** @return 对象 URI，写回 MemoryRecord.storageRef */
    String put(String path, byte[] content, String contentType);

    Optional<byte[]> get(String uri);

    void delete(String uri);

    String sha256(byte[] content);
}
