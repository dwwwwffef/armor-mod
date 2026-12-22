package armorindication.util;

import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a price such as "Цена: $1,500,000" or "Цена: 1.5кк" from item lore. */
public final class PriceParser {
    private static final Pattern NUMBER = Pattern.compile(
            "(\\d{1,3}(?:[ ,.'_\\u00a0\\u202f]\\d{3})+(?!\\d)|\\d+(?:[.,]\\d+)?)"
            + "(?:\\s*(млрд|млн|тыс|кк|kk|к|k|м|m|b)(?!\\p{L}))?");
    private static final String[] KEYWORDS = {"цена", "ценa", "цeна", "цeнa", "стоимость", "price", "cost"};
    private static final String[] PER_UNIT = {"за 1", "за шт", "за ед", "за один", "per item", "each"};

    private PriceParser() {
    }

    public static OptionalLong fromLore(List<String> lines) {
        // First the lines that name the price, then lines that only carry a currency sign.
        for (String raw : lines) {
            String line = normalize(raw);
            if (isPerUnit(line)) {
                continue;
            }
            for (String keyword : KEYWORDS) {
                int at = line.indexOf(keyword);
                if (at >= 0) {
                    OptionalLong price = parse(line.substring(at + keyword.length()));
                    if (price.isPresent()) {
                        return price;
                    }
                }
            }
        }
        for (String raw : lines) {
            String line = normalize(raw);
            if (!isPerUnit(line) && (line.indexOf('$') >= 0 || line.indexOf('¤') >= 0)) {
                OptionalLong price = parse(line);
                if (price.isPresent()) {
                    return price;
                }
            }
        }
        return OptionalLong.empty();
    }

    /** Parses the first number in the text, with an optional suffix. */
    public static OptionalLong parse(String text) {
        Matcher m = NUMBER.matcher(text.toLowerCase(Locale.ROOT));
        if (!m.find()) {
            return OptionalLong.empty();
        }
        String number = m.group(1);
        String suffix = m.group(2);
        long multiplier = suffix == null ? 1 : switch (suffix) {
            case "к", "k", "тыс" -> 1_000L;
            case "кк", "kk", "м", "m", "млн" -> 1_000_000L;
            default -> 1_000_000_000L;
        };
        boolean grouped = number.matches("\\d{1,3}(?:\\D\\d{3})+");
        // "1.500кк" means one and a half million, not 1500 million.
        if (grouped && suffix != null && number.matches("\\d{1,3}[.,]\\d{3}")) {
            grouped = false;
        }
        String clean = grouped ? number.replaceAll("\\D", "") : number.replace(',', '.');
        try {
            return OptionalLong.of(Math.round(Double.parseDouble(clean) * multiplier));
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    private static boolean isPerUnit(String line) {
        for (String marker : PER_UNIT) {
            if (line.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String raw) {
        return raw.replaceAll("§.", "")
                .toLowerCase(Locale.ROOT);
    }
}
