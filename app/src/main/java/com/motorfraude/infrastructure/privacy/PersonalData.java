package com.motorfraude.infrastructure.privacy;

import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PersonalData {

    private static final Pattern CPF = Pattern.compile("(?<![\\w-])(\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}|\\d{11})(?![\\w-])");
    private static final Pattern CARD = Pattern.compile(
            "(?<![\\w-])([2-6]\\d{3}([ -])\\d{4}\\2\\d{4}\\2\\d{1,7}|[2-6]\\d{12,18})(?![\\w-])");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@([\\w-]+\\.[\\w.-]+)");

    private PersonalData() {
    }

    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = replace(CARD, text, PersonalData::isCard, "[cartão]");
        masked = replace(CPF, masked, PersonalData::isCpf, "[cpf]");
        return EMAIL.matcher(masked).replaceAll("***@$1");
    }

    public static boolean isDocumentOrCard(String value) {
        if (value == null) {
            return false;
        }
        String compact = value.replaceAll("[ .\\-]", "");
        return isCpf(compact) || isCard(compact);
    }

    private static String replace(Pattern pattern, String text, Predicate<String> sensitive, String label) {
        Matcher matcher = pattern.matcher(text);
        return matcher.replaceAll(m -> Matcher.quoteReplacement(sensitive.test(m.group()) ? label : m.group()));
    }

    private static boolean isCpf(String candidate) {
        String d = candidate.replaceAll("[.\\-]", "");
        if (!d.matches("\\d{11}") || d.chars().distinct().count() == 1) {
            return false;
        }
        return cpfDigit(d, 9) == d.charAt(9) - '0' && cpfDigit(d, 10) == d.charAt(10) - '0';
    }

    private static int cpfDigit(String d, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (d.charAt(i) - '0') * (length + 1 - i);
        }
        return sum * 10 % 11 % 10;
    }

    private static boolean isCard(String candidate) {
        String d = candidate.replaceAll("[ \\-]", "");
        if (!d.matches("[2-6]\\d{12,18}")) {
            return false;
        }
        int sum = 0;
        for (int i = 0; i < d.length(); i++) {
            int n = d.charAt(d.length() - 1 - i) - '0';
            if (i % 2 == 1) {
                n = n * 2 > 9 ? n * 2 - 9 : n * 2;
            }
            sum += n;
        }
        return sum % 10 == 0;
    }
}
