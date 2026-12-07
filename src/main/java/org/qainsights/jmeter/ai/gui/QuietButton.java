package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.gui.ds.DsButton;

/**
 * Package-private adapter over {@link DsButton} preserving existing callers in
 * {@code org.qainsights.jmeter.ai.gui} while unifying all button rendering on
 * the shared design system.
 */
class QuietButton extends DsButton {

    enum Kind {
        GHOST,
        OUTLINED,
        TONAL,
        PRIMARY
    }

    private final Kind legacyKind;

    QuietButton(String text) {
        this(text, Kind.GHOST);
    }

    QuietButton(String text, Kind kind) {
        super(text, toDsKind(kind));
        this.legacyKind = kind == null ? Kind.GHOST : kind;
    }

    @Override
    public QuietButton compact() {
        super.compact();
        return this;
    }

    @Override
    public QuietButton bodyFont() {
        super.bodyFont();
        return this;
    }

    @Override
    public QuietButton iconOnly() {
        super.iconOnly();
        return this;
    }

    @Override
    public QuietButton iconOnly(int size) {
        super.iconOnly(size);
        return this;
    }

    Kind legacyKind() {
        return legacyKind;
    }

    private static DsButton.Kind toDsKind(Kind kind) {
        if (kind == null) {
            return DsButton.Kind.GHOST;
        }
        return switch (kind) {
            case GHOST -> DsButton.Kind.GHOST;
            case OUTLINED -> DsButton.Kind.OUTLINED;
            case TONAL -> DsButton.Kind.TONAL;
            case PRIMARY -> DsButton.Kind.PRIMARY;
        };
    }
}
