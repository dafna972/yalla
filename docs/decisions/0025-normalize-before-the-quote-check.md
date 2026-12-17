# 0025. Source and excerpt are normalized before the quote check, and the stored excerpt keeps the model's characters

Status: Accepted (Milestone 8 work, decided 2026-12-17)

## Context

ADR 0010 and ADR 0014 require every source excerpt and every date's words to quote the message. The check is a substring match after whitespace is collapsed. Hebrew mail breaks it in ways the model cannot control:

- niqqud (vowel points) and cantillation marks, which some messages carry and others do not,
- bidirectional control marks (U+200E, U+200F, U+202A to U+202E, U+2066 to U+2069) that email clients insert,
- typographic quote marks, including the Hebrew geresh and gershayim, where a message uses “ ” and the model returns ", or the reverse,
- composed and decomposed forms of the same letter.

A quote that differs only in these characters is a correct quote, and rejecting it is a false rejection. The review (point 3) expects these to be a meaningful share of rejections. Normalization must not weaken the check: a different word must still be rejected.

## Decision

1. **Both the message and every excerpt are compared in one form** (`ExtractionParser.comparable`), in this order:
   1. Unicode NFC.
   2. Format characters removed (general category Cf), which covers the bidi controls and the zero-width characters.
   3. Hebrew points and cantillation marks removed (non-spacing marks in U+0591 to U+05C7).
   4. Quote marks unified to ASCII: `'` for single quotes and geresh, `"` for double quotes, gershayim, and guillemets.
   5. Whitespace collapsed.
2. **Only the comparison is normalized.** The stored excerpt is the model's text with whitespace collapsed, so a source reference shows what the model quoted. It is not replaced with the normalized form.
3. **Date words (`dateText`) use the same check,** so a date is still tied to words in the message.
4. **Nothing else changes.** Titles, facts and descriptions are not normalized, and the control-character check on them is unchanged.

## Consequences

- **The check is more lenient for these characters only.** Two strings that differ only by niqqud, quote marks or invisible characters now match. A different letter, word or digit still fails. The tests cover both.
- **Niqqud can change meaning** (vowel points distinguish some words). The check accepts a quote that drops the points. That is the accepted cost: an excerpt is evidence that the text exists, not a guarantee of its vowels. The date check (ADR 0014) still limits what a wrong reading can do.
- **Compatibility forms are not folded.** NFKC is not used, so presentation forms (U+FB2A and similar) still differ from their base letters. This is a known residual, found in the eval rather than assumed.
- **The stored excerpt can differ in quote marks from the message.** Anyone reading a source reference sees the model's characters. Storing the message's own span would need position mapping through normalization, and that is left for later.
- **Rejected: normalize the stored excerpt too.** It would hide what the model produced, which is the evidence an adult needs when a decision looks wrong.
- **Rejected: fuzzy matching.** It would accept a near-miss word ("today" for "tomorrow"), which is the exact failure the quote check exists to stop.
