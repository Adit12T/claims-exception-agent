package io.github.adit12t.claims;

import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionType;
import io.github.adit12t.claims.resolve.ReferenceData;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

/** Shared test data: the reference CSVs and the labelled cases in sample-data/exceptions.csv. */
public final class Fixtures {

    public static final BigDecimal LIMIT = new BigDecimal("1000.00");

    public record Labelled(ClaimException exception, String expectedAction, String expectedRoute, String note) {}

    private Fixtures() {}

    public static ReferenceData reference() {
        return ReferenceData.load(LIMIT);
    }

    public static List<Labelled> labelled() {
        try {
            return Files.readAllLines(Path.of("sample-data/exceptions.csv")).stream().skip(1)
                    .filter(l -> !l.isBlank()).map(l -> l.split(",", -1)).map(r -> new Labelled(
                            new ClaimException(r[0], r[1], ExceptionType.valueOf(r[2]), r[3], r[4], r[5], r[6], r[7],
                                    r[8], LocalDate.parse(r[9]), new BigDecimal(r[10])),
                            r[11], r[12], r[13]))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static ClaimException byId(String id) {
        return labelled().stream().filter(l -> l.exception().id().equals(id)).findFirst().orElseThrow().exception();
    }
}
