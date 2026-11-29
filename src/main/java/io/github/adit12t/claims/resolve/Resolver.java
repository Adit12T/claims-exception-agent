package io.github.adit12t.claims.resolve;

import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.Proposal;

import java.util.List;

/** Proposes a resolution from the exception and its evidence. Implementations never apply anything. */
public interface Resolver {

    Proposal propose(ClaimException exception, List<Evidence> evidence);
}
