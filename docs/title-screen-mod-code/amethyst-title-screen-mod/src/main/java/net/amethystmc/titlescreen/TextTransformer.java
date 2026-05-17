package net.amethystmc.titlescreen;

/**
 * Stateless helper that applies {@link ScreensConfig.Defaults}-driven text rewrites:
 * uppercase, prefix-each-word, suffix-each-word. Centralized so the mixin on
 * {@code GuiGraphics} doesn't grow word-splitting logic.
 *
 * <p>"Word" = run of non-whitespace characters. Whitespace, including tabs and
 * newlines, is preserved exactly. Empty / null / no-op cases short-circuit to
 * return the original string unchanged.
 */
public final class TextTransformer {
    private TextTransformer() {
    }

    public static String apply(String input, ScreensConfig.Defaults defaults) {
        if (input == null || input.isEmpty() || defaults == null) return input;
        if (!defaults.hasTextTransform()) return input;

        boolean upper = Boolean.TRUE.equals(defaults.uppercase);
        String prefix = defaults.textPrefix == null ? "" : defaults.textPrefix;
        String suffix = defaults.textSuffix == null ? "" : defaults.textSuffix;
        boolean wrapEachWord = !prefix.isEmpty() || !suffix.isEmpty();

        if (!upper && !wrapEachWord) return input;

        StringBuilder out = new StringBuilder(input.length() + 8);
        int i = 0;
        while (i < input.length()) {
            int wordStart = i;
            while (i < input.length() && !Character.isWhitespace(input.charAt(i))) i++;
            if (i > wordStart) {
                if (!prefix.isEmpty()) out.append(prefix);
                String word = input.substring(wordStart, i);
                out.append(upper ? word.toUpperCase(java.util.Locale.ROOT) : word);
                if (!suffix.isEmpty()) out.append(suffix);
            }
            while (i < input.length() && Character.isWhitespace(input.charAt(i))) {
                out.append(input.charAt(i));
                i++;
            }
        }
        return out.toString();
    }
}
