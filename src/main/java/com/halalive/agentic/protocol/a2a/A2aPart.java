/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.a2a;

import lombok.Builder;
import lombok.Data;

import java.util.Map;

/**
 * 标准协议④：A2A 消息片段（text / file / data）。
 *
 * @author devon
 */
@Data
@Builder
public class A2aPart {

    /** text / file / data。 */
    private String kind;
    private String text;
    /** kind=data 时的结构化内容。 */
    private Map<String, Object> data;
    /** kind=file 时的地址与类型。 */
    private String fileUri;
    private String mimeType;

    public static A2aPart text(String text) {
        return A2aPart.builder().kind("text").text(text).build();
    }

    public static A2aPart data(Map<String, Object> data) {
        return A2aPart.builder().kind("data").data(data).build();
    }
}
