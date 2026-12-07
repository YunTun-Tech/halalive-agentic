/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.impl.file;

import com.halalive.agentic.memory.spi.MemoryDocumentStore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * L2 文档层的本地文件实现：一条记忆一个 markdown 文件，人可读、可 git 化、可迁移。
 *
 * <p>目录结构（root 可配，默认 {@code ~/.halalive/memory}）：</p>
 * <pre>
 * &lt;root&gt;/&lt;space&gt;/&lt;scope 路径去掉前导斜杠&gt;/&lt;meaning&gt;/&lt;key&gt;-v&lt;version&gt;.md
 * </pre>
 *
 * <p>写入用「临时文件 + 原子替换」，避免进程崩溃留下半截文件。</p>
 *
 * @author devon
 */
public final class MarkdownDocumentStore implements MemoryDocumentStore {

    private final Path root;

    public MarkdownDocumentStore(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public MarkdownDocumentStore() {
        this(Path.of(System.getProperty("user.home"), ".halalive", "memory"));
    }

    @Override
    public String put(String path, byte[] content, String contentType) {
        Path target = resolve(path);
        try {
            Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.write(tmp, content);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return target.toUri().toString();
        } catch (IOException e) {
            throw new UncheckedIOException("write markdown failed: " + target, e);
        }
    }

    @Override
    public Optional<byte[]> get(String uri) {
        Path p = toPath(uri);
        try {
            return Files.exists(p) ? Optional.of(Files.readAllBytes(p)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("read markdown failed: " + p, e);
        }
    }

    @Override
    public void delete(String uri) {
        try {
            Files.deleteIfExists(toPath(uri));
        } catch (IOException e) {
            throw new UncheckedIOException("delete markdown failed: " + uri, e);
        }
    }

    @Override
    public String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public Path root() {
        return root;
    }

    /** 便捷方法：写字符串，默认 text/markdown。 */
    public String putMarkdown(String path, String markdown) {
        return put(path, markdown.getBytes(StandardCharsets.UTF_8), "text/markdown");
    }

    private Path resolve(String path) {
        String rel = path == null ? "" : path.replace('\\', '/');
        while (rel.startsWith("/")) {
            rel = rel.substring(1);
        }
        Path target = root.resolve(rel).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("path escapes memory root: " + path);
        }
        return target;
    }

    private Path toPath(String uri) {
        if (uri == null) {
            throw new IllegalArgumentException("uri is null");
        }
        if (uri.startsWith("file://")) {
            return Path.of(java.net.URI.create(uri)).normalize();
        }
        return resolve(uri);
    }
}
