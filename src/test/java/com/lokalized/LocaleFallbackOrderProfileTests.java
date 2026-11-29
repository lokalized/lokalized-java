/*
 * Copyright 2026 Revetware LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.lokalized;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Replays the additive portable profile for nearest canonical parent selection. */
public class LocaleFallbackOrderProfileTests {
  private static final String SHA256 = "a0874968f43ab3baee52d3d11e89554aafa4fcbc54feb80ab7ebe7975f84e299";

  @Test
  public void sharedFallbackOrderCases() throws Exception {
    runProfile("locale-fallback-order-v1", SHA256, 11);
    runProfile("locale-selection-v1", "dc7a730b9ddf529df1a73e1beca85c86b3f5fcf3527c71c7886ae16797e398bc", 6);
    runProfile("locale-alias-selection-v1", "b52f55ce0483a18d1670dcceb421f518084202b7d15daa0db5ffe7bbddc4a36d", 4);
  }

  private void runProfile(String profileID, String sha256, int expectedCount) throws Exception {
    byte[] bytes;
    try (InputStream input = getClass().getResourceAsStream("/" + profileID + ".json")) {
      assertNotNull(input);
      bytes = input.readAllBytes();
    }
    StringBuilder digest = new StringBuilder();
    for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes))
      digest.append(String.format(Locale.ROOT, "%02x", value & 0xff));
    assertEquals(sha256, digest.toString());
    MinimalJson.JsonObject profile = MinimalJson.Json.parse(new String(bytes, StandardCharsets.UTF_8)).asObject();
    assertEquals(profileID, profile.get("profileID").asString());
    assertEquals("1.0.0", profile.get("profileVersion").asString());
    String key = profile.get("key").asString();
    int count = 0;
    for (MinimalJson.JsonValue value : profile.get("cases").asArray()) {
      runCase(key, value.asObject());
      count++;
    }
    assertEquals(expectedCount, count);
  }

  @Test
  public void materializedExtlangAndGrandfatheredSpellingsKeepTheirLoadedCatalog() {
    Locale mandarin = Locale.forLanguageTag("cmn");
    Map<Locale, List<LocalizedString>> catalogs = new LinkedHashMap<>();
    for (Locale locale : List.of(Locale.CHINESE, mandarin, Locale.ENGLISH))
      catalogs.put(locale, List.of(new LocalizedString.Builder("K").translation(locale.toLanguageTag()).build()));
    Strings strings = Strings.withFallbackLocale(Locale.ENGLISH).localizedStringSupplier(() -> catalogs)
        .localeSupplier(matcher -> Locale.ENGLISH)
        .tiebreakerLocalesByLanguageCode(Map.of("zh", List.of(Locale.CHINESE, mandarin))).build();
    for (String tag : List.of("zh-cmn", "zh-guoyu")) {
      assertEquals(mandarin, Locale.forLanguageTag(tag));
      assertEquals(mandarin, strings.bestMatchFor(Locale.forLanguageTag(tag)));
      assertEquals(mandarin, strings.bestMatchFor(List.of(new Locale.LanguageRange(tag))));
      LocaleMatchResult parsed = strings.matchFor(strings.parseLanguageRanges(tag));
      assertEquals(mandarin, parsed.getLocale().orElse(null));
      assertEquals(LocaleMatchType.EXACT, parsed.getMatchType());
      assertEquals(new Locale.LanguageRange("cmn"), parsed.getLanguageRange().orElse(null));
    }
  }

  @Test
  public void overriddenAliasRegionCannotAcquireParentSpecificity() {
    Locale requested = Locale.forLanguageTag("prs-GB");
    Locale iran = Locale.forLanguageTag("fa-IR");
    Locale afghanistan = Locale.forLanguageTag("fa-AF");
    Map<Locale, List<LocalizedString>> catalogs = new LinkedHashMap<>();
    for (Locale locale : List.of(iran, afghanistan, Locale.FRENCH))
      catalogs.put(locale, List.of(new LocalizedString.Builder("K").translation(locale.toLanguageTag()).build()));
    Strings strings = Strings.withFallbackLocale(Locale.FRENCH)
        .localizedStringSupplier(() -> catalogs)
        .tiebreakerLocalesByLanguageCode(Map.of("fa", List.of(iran, afghanistan)))
        .localeSupplier(matcher -> requested)
        .build();

    // Neither regional catalog is a parent of fa-GB. The alias default AF must not acquire stronger
    // specificity through the stripped raw prs ancestor and suppress the configured likely-subtag tie.
    for (LocaleMatchResult match : List.of(strings.matchFor(requested),
        strings.matchFor(strings.parseLanguageRanges("prs-GB")))) {
      assertEquals(iran, match.getLocale().orElse(null));
      assertEquals(LocaleMatchType.LIKELY_SUBTAG, match.getMatchType());
    }
    assertEquals("fa-IR", strings.getResult("K", TranslationOptions.forLocale(requested)).getTranslation());
  }

  @Test
  public void parsedAliasesKeepTheSourcePreferenceWhileExplicitMembersKeepTheirPositions() throws Exception {
    Locale hebrew = Locale.forLanguageTag("he");
    Locale regional = Locale.forLanguageTag("he-GB");
    Map<Locale, List<LocalizedString>> catalogs = new LinkedHashMap<>();
    for (Locale locale : List.of(hebrew, regional, Locale.FRENCH))
      catalogs.put(locale, List.of(new LocalizedString.Builder("K").translation(locale.toLanguageTag()).build()));
    for (LanguageRangeEquivalents source : LanguageRangeEquivalents.values()) {
      Strings strings = Strings.withFallbackLocale(Locale.FRENCH).languageRangeEquivalents(source)
          .localizedStringSupplier(() -> catalogs).localeSupplier(matcher -> Locale.FRENCH)
          .tiebreakerLocalesByLanguageCode(Map.of("he", List.of(hebrew, regional))).build();
      List<Locale.LanguageRange> parsed = strings.parseLanguageRanges("iw-GB,fr");
      LocaleMatchResult match = strings.matchFor(parsed);
      assertEquals(regional, match.getLocale().orElse(null));
      assertEquals(new Locale.LanguageRange("he-gb"), match.getLanguageRange().orElse(null));
      assertEquals(regional, strings.bestMatchFor(match.getRequestedLanguageRanges()));
      LocaleMatchResult restored = roundTrip(match);
      assertEquals(match, restored);
      assertEquals(match.hashCode(), restored.hashCode());
      assertEquals(regional, strings.bestMatchFor(restored.getRequestedLanguageRanges()));
      LocaleMatchResult explicit = new LocaleMatchResult(new ArrayList<>(parsed), regional,
          match.getLanguageRange().orElseThrow(AssertionError::new), 1.0, match.getMatchType(), Locale.FRENCH, match.getConsideredLocales());
      assertNotEquals(match, explicit);
      assertEquals(explicit, roundTrip(explicit));
      assertEquals(hebrew, strings.bestMatchFor(roundTrip(explicit).getRequestedLanguageRanges()));
      assertEquals(hebrew, strings.bestMatchFor(new ArrayList<>(parsed)));

      // Produced by the published 3.1.2 JAR on JDK 21 for this registry and the header iw-GB.
      try (InputStream input = getClass().getResourceAsStream("/locale-match-result-3.1.2.base64")) {
        assertNotNull(input);
        try (ObjectInputStream stream = new ObjectInputStream(Base64.getMimeDecoder().wrap(input))) {
          LocaleMatchResult historical = (LocaleMatchResult) stream.readObject();
          assertEquals(hebrew, historical.getLocale().orElse(null));
          assertEquals(hebrew, strings.bestMatchFor(historical.getRequestedLanguageRanges()));
        }
      }
      assertEquals(Locale.FRENCH, strings.bestMatchForAcceptLanguage("fr,iw-GB"));
      assertEquals(Locale.FRENCH, strings.bestMatchForAcceptLanguage("fr;q=0.9,iw-GB;q=0.5"));
      assertEquals(hebrew, strings.bestMatchForAcceptLanguage("iw-GB;q=0,he;q=1"));
      assertEquals(Locale.FRENCH, strings.bestMatchForAcceptLanguage("iw-GB;q=0,*;q=1"));
      assertEquals("he-GB", strings.getResult("K", TranslationOptions.forLanguageRanges(parsed)).getTranslation());
      assertEquals("he", strings.getResult("K", TranslationOptions.forLanguageRanges(new ArrayList<>(parsed))).getTranslation());
    }
  }

  @Test
  public void hashingARangeBeforeMatchingOrSerializingPreservesItsValue() throws Exception {
    Locale.LanguageRange requested = new Locale.LanguageRange("fr", 0.75);
    requested.hashCode();
    Locale.LanguageRange selected = new Locale.LanguageRange("fr", 0.75);
    LocaleMatchResult result = new LocaleMatchResult(List.of(requested), Locale.FRENCH, selected, 0.75,
        LocaleMatchType.EXACT, Locale.FRENCH, List.of(Locale.FRENCH));
    assertEquals(result, roundTrip(result));
    assertEquals(TranslationOptions.forLanguageRanges(List.of(requested)),
        TranslationOptions.forLanguageRanges(List.of(selected)));
  }

  @Test
  public void invalidSerializedAliasSourcesAreRejected() throws Exception {
    List<Locale.LanguageRange> ranges = IanaLanguageEquivalents.parse("iw-GB;q=0.8,fr;q=0.4");
    LocaleMatchResult match = new LocaleMatchResult(ranges, null, null, null, LocaleMatchType.NONE,
        Locale.FRENCH, List.of(Locale.FRENCH));
    Method replace = LocaleMatchResult.class.getDeclaredMethod("writeReplace");
    replace.setAccessible(true);
    Object proxy = replace.invoke(match);
    Field sources = proxy.getClass().getDeclaredField("requestedLanguageRangeSources");
    sources.setAccessible(true);
    String[] origin = (String[]) sources.get(proxy);
    // The second entry is he-gb, generated by iw-gb. A later or unknown origin is invalid.
    for (String invalid : List.of("fr", "he-gb", "unknown")) {
      origin[1] = invalid;
      assertThrows(InvalidObjectException.class, () -> roundTrip(proxy));
    }
    origin[1] = "iw-gb";
    origin[2] = "iw-gb"; // fr has a different weight from iw-gb.
    assertThrows(InvalidObjectException.class, () -> roundTrip(proxy));
  }

  private static LocaleMatchResult roundTrip(Object value) throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
      output.writeObject(value);
    }
    try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      return (LocaleMatchResult) input.readObject();
    }
  }

  private static void runCase(String key, MinimalJson.JsonObject row) {
    String id = row.get("id").asString();
    String requestedTag = row.get("requestedLocale").asString();
    Locale requestedLocale = Locale.forLanguageTag(requestedTag);
    Locale fallbackLocale = Locale.forLanguageTag(row.get("fallbackLocale").asString());
    Map<Locale, Set<LocalizedString>> catalogs = new LinkedHashMap<>();
    MinimalJson.JsonObject catalogJSON = row.get("catalogs").asObject();
    for (String tag : catalogJSON.names()) {
      Locale locale = Locale.forLanguageTag(tag);
      catalogs.put(locale, LocalizedStringLoader.parse(new StringReader(catalogJSON.get(tag).toString()), locale, id));
    }
    Map<String, List<Locale>> ties = new LinkedHashMap<>();
    MinimalJson.JsonObject tieJSON = row.get("tiebreakerLocalesByLanguageCode").asObject();
    for (String language : tieJSON.names())
      ties.put(language, locales(tieJSON.get(language)));
    Strings strings = Strings.withFallbackLocale(fallbackLocale)
        .localizedStringSupplier(() -> catalogs)
        .tiebreakerLocalesByLanguageCode(ties)
        .localeSupplier(matcher -> requestedLocale)
        .build();

    MinimalJson.JsonObject expected = row.get("expected").asObject();
    Locale matchedLocale = Locale.forLanguageTag(expected.get("matchedLocale").asString());
    LocaleMatchType matchType = LocaleMatchType.valueOf(expected.get("matchType").asString()
        .toUpperCase(Locale.ROOT).replace('-', '_'));
    List<Locale.LanguageRange> ranges = strings.parseLanguageRanges(requestedTag);
    for (LocaleMatchResult match : List.of(strings.matchFor(requestedLocale), strings.matchFor(ranges))) {
      assertEquals(matchedLocale, match.getLocale().orElse(null), id);
      assertEquals(matchType, match.getMatchType(), id);
    }
    assertEquals(matchedLocale, strings.bestMatchForAcceptLanguage(requestedTag), id);

    TranslationResult direct = strings.getResult(key, TranslationOptions.forLocale(requestedLocale));
    TranslationResult ranged = strings.getResult(key, TranslationOptions.forLanguageRanges(ranges));
    Strings negotiatedStrings = Strings.withFallbackLocale(fallbackLocale)
        .localizedStringSupplier(() -> catalogs)
        .tiebreakerLocalesByLanguageCode(ties)
        .localeMatchSupplier(matcher -> matcher.matchFor(requestedLocale))
        .build();
    TranslationResult negotiated = negotiatedStrings.getResult(key);
    for (TranslationResult result : List.of(direct, ranged, negotiated)) {
      assertEquals(TranslationResultStatus.TRANSLATED, result.getStatus(), id);
      assertEquals(expected.get("translation").asString(), result.getTranslation(), id);
      assertEquals(matchedLocale, result.getResolvedLocale().orElse(null), id);
    }
    assertEquals(locales(expected.get("directAttemptedLocales")), direct.getAttemptedLocales(), id);
    assertEquals(List.of(matchedLocale), ranged.getAttemptedLocales(), id);
    assertEquals(List.of(matchedLocale), negotiated.getAttemptedLocales(), id);
  }

  private static List<Locale> locales(MinimalJson.JsonValue value) {
    List<Locale> locales = new ArrayList<>();
    for (MinimalJson.JsonValue tag : value.asArray())
      locales.add(Locale.forLanguageTag(tag.asString()));
    return locales;
  }
}
