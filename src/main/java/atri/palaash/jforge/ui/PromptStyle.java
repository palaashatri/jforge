package atri.palaash.jforge.ui;

import java.util.List;

/** Style presets, applied as wording added to the prompt and negative prompt. */
record PromptStyle(String name, String template, String negative) {

    static final List<PromptStyle> ALL = List.of(
            new PromptStyle("None", "%s", ""),
            new PromptStyle("Cinematic", "%s, cinematic lighting, shallow depth of field, film still",
                    "flat lighting, snapshot"),
            new PromptStyle("Sketch", "pencil sketch of %s, hand drawn, monochrome", "color, photograph"),
            new PromptStyle("Product", "%s, studio product photograph, soft light, clean background",
                    "clutter, harsh shadows"),
            new PromptStyle("Illustration", "digital illustration of %s, clean lines, vivid colors",
                    "photograph, photorealistic"));

    static PromptStyle named(String name) {
        return ALL.stream().filter(s -> s.name().equals(name)).findFirst().orElse(ALL.get(0));
    }

    String prompt(String text) {
        return String.format(template, text);
    }

    String negativePrompt(String text) {
        if (negative.isEmpty()) {
            return text;
        }
        return text.isBlank() ? negative : text + ", " + negative;
    }
}
