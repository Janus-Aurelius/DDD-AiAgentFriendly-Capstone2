// The caller supplies the observed dataset only. Latent truth has no feature path.
export function visibleObservation(observed, sku, days, day, origin) {
    if (day < 0 || day > origin) return undefined;
    const row = observed[sku * days + day];
    return row && row.recorded <= origin ? row : undefined;
}
