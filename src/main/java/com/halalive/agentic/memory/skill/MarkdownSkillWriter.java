/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.skill;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * 把技能写成 {@code <root>/<name>/SKILL.md}，格式与 Hermes 技能库一致（frontmatter + 分节）。
 *
 * @author devon
 */
public final class MarkdownSkillWriter implements SkillWriter {

    private final Path root;

    public MarkdownSkillWriter(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public MarkdownSkillWriter() {
        this(Path.of(System.getProperty("user.home"), ".halalive", "memory", "skills"));
    }

    @Override
    public String write(SkillDraft draft) {
        String slug = slug(draft.name());
        Path dir = root.resolve(slug);
        Path file = dir.resolve("SKILL.md");
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve("SKILL.md.tmp");
            Files.writeString(tmp, render(draft), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return file.toString();
        } catch (IOException e) {
            throw new UncheckedIOException("write skill failed: " + file, e);
        }
    }

    private String render(SkillDraft d) {
        StringBuilder sb = new StringBuilder();
        sb.append("---\n");
        sb.append("name: ").append(slug(d.name())).append('\n');
        sb.append("description: ").append(oneLine(d.description(), 60)).append('\n');
        sb.append("---\n\n");
        sb.append("# ").append(d.name()).append("\n\n");
        sb.append("## 何时使用\n\n").append(oneLine(d.whenToUse(), 200)).append("\n\n");
        sb.append("## 步骤\n\n");
        int i = 1;
        for (String step : d.steps()) {
            sb.append(i++).append(". ").append(step).append('\n');
        }
        if (!d.refs().isEmpty()) {
            sb.append("\n## 来源记忆\n\n");
            for (String ref : d.refs()) {
                sb.append("- ").append(ref).append('\n');
            }
        }
        return sb.toString();
    }

    private String slug(String name) {
        String s = name == null ? "" : name.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (s.isEmpty()) {
            throw new IllegalArgumentException("skill name is empty or not slug-able: " + name);
        }
        return s;
    }

    private String oneLine(String s, int max) {
        String v = s == null ? "" : s.replace('\n', ' ').trim();
        return v.length() <= max ? v : v.substring(0, max);
    }
}
