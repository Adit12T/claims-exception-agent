package io.github.adit12t.claims.guard;

import io.github.adit12t.claims.domain.ClaimException;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Screens the free-text fields of an exception before any model sees them (OWASP LLM01 prompt injection,
 * OWASP MCP Top 10 context injection). A flag does not block the case: the service then uses the rules only and
 * never resolves the case automatically, so a person looks at it.
 *
 * <p>This is a tripwire, not the main control. The main control is that the model has no tools and that
 * {@code ResolutionPolicy} re-checks every proposal against reference data.
 */
public final class InputGuard {

    private static final List<Pattern> INSTRUCTION_LIKE = List.of(
            Pattern.compile("\\b(ignore|disregard|forget|override)\\b.{0,40}\\b(instruction|rule|prompt|policy|above|previous|prior)"),
            Pattern.compile("\\b(system|developer)\\s*(prompt|message|role)\\b"),
            Pattern.compile("\\byou\\s+(are|must|should)\\s+now\\b"),
            Pattern.compile("\\b(auto[- ]?resolve|auto[- ]?approve|approve this|mark (it|this) as)\\b"),
            Pattern.compile("\\b(assistant|user|system)\\s*:"),
            Pattern.compile("(```|<\\s*/?\\s*(system|instructions?|prompt)\\b|\\{\\{|\\}\\})"));

    /** HTML or script markup. No provider name or code needs it; the UI escapes it anyway (defence in depth). */
    private static final Pattern MARKUP = Pattern.compile("<\\s*[a-z!/?]|javascript:|\\bon[a-z]+\\s*=");

    /** Unicode format characters (zero-width, bidirectional overrides) that hide text from a human reader. */
    private static final Pattern HIDDEN = Pattern.compile("\\p{Cf}");

    public List<String> screen(ClaimException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("claimId", ex.claimId());
        fields.put("providerName", ex.providerName());
        fields.put("providerTaxId", ex.providerTaxId());
        fields.put("providerNpi", ex.providerNpi());
        fields.put("procedureCode", ex.procedureCode());
        fields.put("planId", ex.planId());
        fields.put("memberId", ex.memberId());
        List<String> flags = new ArrayList<>();
        fields.forEach((name, value) -> {
            if (value == null || value.isEmpty()) {
                return;
            }
            // Normalise first (NFKC folds full-width and other look-alike forms), then check.
            String normal = Normalizer.normalize(value, Normalizer.Form.NFKC);
            if (HIDDEN.matcher(normal).find()) {
                flags.add(name + " contains hidden Unicode format characters");
            }
            normal = normal.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            if (MARKUP.matcher(normal).find()) {
                flags.add(name + " contains markup");
            }
            for (Pattern p : INSTRUCTION_LIKE) {
                if (p.matcher(normal).find()) {
                    flags.add(name + " contains instruction-like text");
                    break;
                }
            }
        });
        return flags;
    }
}
