package openmsme.schemes.domain;

/**
 * The distributor's own preferences, not rules from any circular.
 *
 * @param currency  INR or PHP — only changes how amounts are shown
 * @param tolerance a settlement within this many minor units of the claim counts as settled (rounding on the company's side)
 * @param warnDays  warn this many days before a claim deadline while money is still unlodged
 * @param ageDays   flag a lodged claim still unsettled after this many days
 */
public record Settings(String currency, long tolerance, int warnDays, int ageDays) {

    public static final Settings DEFAULT = new Settings("INR", 0, 15, 60);

    public Settings {
        currency = Scheme.clean(currency).toUpperCase(java.util.Locale.ROOT);
        if (!currency.equals("INR") && !currency.equals("PHP")) {
            throw new IllegalArgumentException("currency must be INR or PHP");
        }
        if (tolerance < 0 || warnDays < 0 || ageDays < 0) {
            throw new IllegalArgumentException("settings cannot be negative");
        }
    }
}
