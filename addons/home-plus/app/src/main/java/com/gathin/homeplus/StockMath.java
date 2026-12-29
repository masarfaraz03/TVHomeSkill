package com.gathin.homeplus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** The stocks view's holdings and sums. Plain Java and BigDecimal, so every rupee amount is exact to the paisa. */
final class StockMath {
    static final class Holding {
        String symbol, name, company;
        String[] words;
        BigDecimal qty, invested;
    }

    static final class Profile {
        String name;
        final List<Holding> holdings = new ArrayList<>();
    }

    /** A price now and the close it is measured against. */
    static final class Quote {
        BigDecimal price, previous;

        Quote(BigDecimal price, BigDecimal previous) {
            this.price = price;
            this.previous = previous;
        }
    }

    /** Sums over one or more holdings. */
    static final class Totals {
        BigDecimal invested = BigDecimal.ZERO, value = BigDecimal.ZERO, day = BigDecimal.ZERO;

        void add(Holding h, Quote q) {
            invested = invested.add(h.invested);
            value = value.add(h.qty.multiply(q.price));
            day = day.add(h.qty.multiply(q.price.subtract(q.previous)));
        }

        BigDecimal overall() {
            return value.subtract(invested);
        }

        double overallPct() {
            return pct(overall(), invested);
        }

        double dayPct() {
            return pct(day, value.subtract(day));
        }
    }

    private StockMath() {
    }

    /** "Profile;SYMBOL|name|company|news,words|quantity|invested;…/Profile;…" from local.properties. */
    static List<Profile> parse(String text) {
        List<Profile> out = new ArrayList<>();
        if (text.trim().isEmpty()) return out;
        for (String part : text.split("/")) {
            String[] items = part.split(";");
            Profile p = new Profile();
            p.name = items[0].trim();
            for (int i = 1; i < items.length; i++) {
                String[] f = items[i].split("\\|");
                Holding h = new Holding();
                h.symbol = f[0].trim();
                h.name = f[1].trim();
                h.company = f[2].trim();
                h.words = f[3].split(",");
                h.qty = new BigDecimal(f[4].trim());
                h.invested = new BigDecimal(f[5].trim());
                p.holdings.add(h);
            }
            out.add(p);
        }
        return out;
    }

    static double pct(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? 0 : part.doubleValue() / whole.doubleValue() * 100;
    }

    /** ₹36,20,810.08: the last three digits, then twos. */
    static String rupees(BigDecimal v) {
        // Whole shares at paisa prices never need more than two places; a fraction of a share would.
        BigDecimal two = v.abs().stripTrailingZeros();
        if (two.scale() < 2) two = two.setScale(2, RoundingMode.UNNECESSARY);
        String s = two.toPlainString();
        int dot = s.indexOf('.');
        String whole = s.substring(0, dot), rest = s.substring(dot);
        StringBuilder b = new StringBuilder();
        int n = whole.length();
        for (int i = 0; i < n; i++) {
            int left = n - i;
            if (i > 0 && (left == 3 || (left > 3 && left % 2 == 1))) b.append(',');
            b.append(whole.charAt(i));
        }
        return (v.signum() < 0 ? "-" : "") + "₹" + b + rest;
    }

    /** With a plus on gains: +₹550.00, -₹15,873.78, ₹0.00. */
    static String signed(BigDecimal v) {
        return (v.signum() > 0 ? "+" : "") + rupees(v);
    }

    /** Axis labels only: 3.88 L, 45 K. */
    static String brief(double v) {
        double a = Math.abs(v);
        String s = a >= 1e7 ? trim(a / 1e7) + " Cr" : a >= 1e5 ? trim(a / 1e5) + " L" : a >= 1e3 ? trim(a / 1e3) + " K" : trim(a);
        return (v < 0 ? "-₹" : "₹") + s;
    }

    private static String trim(double d) {
        String s = String.format(java.util.Locale.ENGLISH, "%.2f", d);
        return s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
    }
}
