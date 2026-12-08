package openmsme.schemes.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Lines up, for one scheme, what the sales earned (accrued), what was claimed
 * from the company (lodged), and what the company's credit notes paid
 * (settled) — and says what is wrong.
 */
public final class Reconciliation {

    private Reconciliation() {
    }

    public enum Status {
        ACCRUING("Running"),
        NOTHING_EARNED("Nothing earned"),
        TO_LODGE("To lodge"),
        AWAITING("Lodged, awaiting credit note"),
        SHORT("Short-settled"),
        SETTLED("Settled"),
        OVER("Over-settled"),
        CLOSED("Closed");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Finding(Level level, String message) {
        public enum Level { BAD, WARN }
    }

    /** A credit note's allocation to this scheme. */
    public record Settlement(String noteId, String number, LocalDate date, long amount) {
    }

    /**
     * @param unlodged  accrued minus lodged, when positive: money earned but not yet claimed
     * @param shortfall lodged minus settled, when positive: claimed but not paid
     */
    public record View(Scheme scheme, Accrual.Result accrual, long lodged, long settled, long unlodged,
                       long shortfall, Status status, List<Settlement> settlements, List<Finding> findings) {
    }

    public static View of(Scheme s, Collection<Sale> sales, Collection<CreditNote> notes, LocalDate today,
                          Settings cfg) {
        Accrual.Result acc = Accrual.compute(s, sales);
        long accrued = acc.total();
        long lodged = s.lodged();
        List<Settlement> settlements = new ArrayList<>();
        long settled = 0;
        for (CreditNote n : notes) {
            long a = n.allocatedTo(s.id());
            if (a > 0) {
                settlements.add(new Settlement(n.id(), n.number(), n.date(), a));
                settled = Math.addExact(settled, a);
            }
        }
        settlements.sort((x, y) -> x.date().compareTo(y.date()));
        long unlodged = Math.max(0, accrued - lodged);
        long shortfall = Math.max(0, lodged - settled);
        String cur = cfg.currency();
        List<Finding> f = new ArrayList<>();
        boolean ended = today.isAfter(s.to());

        Status status;
        if (s.closed()) {
            status = Status.CLOSED;
        } else if (lodged == 0) {
            status = !ended ? Status.ACCRUING : accrued == 0 ? Status.NOTHING_EARNED : Status.TO_LODGE;
        } else if (settled == 0) {
            status = Status.AWAITING;
        } else if (settled < lodged - cfg.tolerance()) {
            status = Status.SHORT;
        } else if (settled > lodged + cfg.tolerance()) {
            status = Status.OVER;
        } else {
            status = Status.SETTLED;
        }

        if (!s.closed()) {
            if (unlodged > 0 && ended) {
                if (s.claimBy() != null && today.isAfter(s.claimBy())) {
                    f.add(bad("The claim window closed on " + s.claimBy() + " with " + Money.show(unlodged, cur)
                            + " earned but not lodged. Ask the company to accept a late claim before it lapses for good."));
                } else if (s.claimBy() != null && ChronoUnit.DAYS.between(today, s.claimBy()) <= cfg.warnDays()) {
                    f.add(warn(Money.show(unlodged, cur) + " earned but not lodged; the claim deadline is "
                            + s.claimBy() + " (" + ChronoUnit.DAYS.between(today, s.claimBy()) + " days)."));
                } else if (lodged > 0) {
                    f.add(warn(Money.show(unlodged, cur) + " earned since the last claim was lodged "
                            + "(sales posted later). Lodge a supplementary claim."));
                } else {
                    f.add(warn("The scheme ended on " + s.to() + "; " + Money.show(unlodged, cur)
                            + " is ready to lodge" + (s.claimBy() == null ? "." : " by " + s.claimBy() + ".")));
                }
            }
            if (lodged > accrued) {
                f.add(bad("Lodged " + Money.show(lodged, cur) + " but the sales now support only "
                        + Money.show(accrued, cur) + " (returns posted after the claim?). Expect the company to "
                        + "deduct " + Money.show(lodged - accrued, cur) + "; correct the claim."));
            }
            if (status == Status.SHORT) {
                f.add(bad("Short-settled by " + Money.show(lodged - settled, cur) + ": claimed "
                        + Money.show(lodged, cur) + ", credit notes allocated " + Money.show(settled, cur)
                        + ". Raise it with the company, or close the scheme with a note if you accept it."));
            }
            if (status == Status.OVER) {
                f.add(warn("Credit notes allocated " + Money.show(settled - lodged, cur)
                        + " more than was claimed. Check the allocation, or lodge the claim it belongs to."));
            }
            if (status == Status.AWAITING) {
                LocalDate last = s.lodgements().get(s.lodgements().size() - 1).date();
                long age = ChronoUnit.DAYS.between(last, today);
                if (age > cfg.ageDays()) {
                    f.add(warn("Claim lodged " + age + " days ago (" + last + ") and no credit note yet. Follow up."));
                }
            }
        }
        if (acc.capped()) {
            f.add(warn("The scheme cap of " + Money.show(s.cap(), cur) + " is reached; the sales earned "
                    + Money.show(acc.gross(), cur) + " before the cap."));
        }
        return new View(s, acc, lodged, settled, unlodged, shortfall, status, List.copyOf(settlements), List.copyOf(f));
    }

    /** Totals across a set of scheme views. */
    public record Totals(long accrued, long lodged, long settled, long unlodged, long shortfall) {
        public static Totals of(Collection<View> views) {
            long a = 0;
            long l = 0;
            long s = 0;
            long u = 0;
            long sh = 0;
            for (View v : views) {
                a += v.accrual().total();
                l += v.lodged();
                s += v.settled();
                u += v.scheme().closed() ? 0 : v.unlodged();
                sh += v.scheme().closed() ? 0 : v.shortfall();
            }
            return new Totals(a, l, s, u, sh);
        }
    }

    private static Finding bad(String m) {
        return new Finding(Finding.Level.BAD, m);
    }

    private static Finding warn(String m) {
        return new Finding(Finding.Level.WARN, m);
    }
}
