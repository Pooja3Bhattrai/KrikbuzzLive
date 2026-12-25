package com.krikbuzz.chat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Rules without AI. They catch known words and simple disguises, but cannot understand a sentence. */
@Component
class WordFilter {
    private static final Pattern CONTACT = Pattern.compile("https?://|www\\.|\\b[\\w-]+\\.(com|net|org|io|xyz|ru|in|me)\\b"
            + "|[\\w.+-]+@[\\w-]+\\.\\w+|(?:\\d[ .()-]?){9,}", Pattern.CASE_INSENSITIVE);
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    /** Single letters with something between them: "i d i o t", "i.d.i.o.t". */
    private static final Pattern SPACED = Pattern.compile("(?<![a-z])(?:[a-z][ ._*-]+){2,}[a-z](?![a-z])");

    private final Pattern blocked;

    WordFilter() {
        try (var in = new ClassPathResource("moderation-words.txt").getInputStream()) {
            String words = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().map(String::strip)
                    .filter(l -> !l.isEmpty() && !l.startsWith("#")).map(WordFilter::stretchable)
                    .collect(Collectors.joining("|"));
            blocked = Pattern.compile("(?<![a-z])(?:" + words + ")(?![a-z])"); // whole words, so "class" is fine
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Clearly abusive, whoever else is asked. */
    boolean isAbusive(String text) {
        String plain = plain(text);
        return blocked.matcher(plain).find()
                || SPACED.matcher(plain).results().anyMatch(r -> blocked.matcher(r.group().replaceAll("[^a-z]", "")).find());
    }

    /** Links and contact details: usually spam. Refused only when no AI is there to judge them. */
    boolean looksLikeSpam(String text) { return CONTACT.matcher(text).find(); }

    /** "idiot" also matches "idiooot"; a space also matches several. */
    private static String stretchable(String word) {
        return word.chars().mapToObj(c -> c == ' ' ? "\\s+" : Pattern.quote(Character.toString(c)) + "+")
                .collect(Collectors.joining());
    }

    /** Lower case, without accents, and with common look-alikes turned back into letters. */
    private static String plain(String text) {
        String letters = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD)).replaceAll("");
        StringBuilder out = new StringBuilder();
        letters.toLowerCase(Locale.ROOT).replaceAll("!(?=[a-z])", "i").codePoints().filter(c -> Character.getType(c) != Character.FORMAT)
                .forEach(c -> out.appendCodePoint(switch (c) {
                    case '0' -> 'o'; case '1' -> 'i'; case '3' -> 'e'; case '4', '@' -> 'a'; case '5', '$' -> 's'; case '7' -> 't';
                    default -> c;
                }));
        return out.toString();
    }
}
