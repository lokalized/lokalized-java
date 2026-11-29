/*
 * Copyright 2017-2022 Product Mog LLC, 2022-2026 Revetware LLC.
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

import org.jspecify.annotations.Nullable;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Locale.LanguageRange;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.Set;

/** Immutable parser output. A generated alias shares the position and weight of its source header member. */
final class ParsedLanguageRanges extends AbstractList<LanguageRange> implements RandomAccess {
	private final List<LanguageRange> ranges;
	private final Map<String, String> aliasSources;

	private ParsedLanguageRanges(List<LanguageRange> ranges, Map<String, String> aliasSources) {
		this.ranges = ranges;
		this.aliasSources = Collections.unmodifiableMap(aliasSources);
	}

	// Both collections are owned exclusively by the parser.
	static List<LanguageRange> of(List<LanguageRange> ranges, Map<String, String> aliasSources) {
		return aliasSources.isEmpty() ? Collections.unmodifiableList(ranges) : new ParsedLanguageRanges(ranges, aliasSources);
	}

	static Map<String, String> aliasSourcesOf(List<LanguageRange> ranges) {
		return ranges instanceof ParsedLanguageRanges ? ((ParsedLanguageRanges) ranges).aliasSources : Collections.emptyMap();
	}

	// Streams written before 3.1.3 have no source array and carry independent preferences.
	static List<LanguageRange> restore(List<LanguageRange> ranges, @Nullable String @Nullable [] sources) {
		if (sources == null)
			return ranges;
		if (ranges.size() != sources.length)
			throw new IllegalArgumentException("Language ranges and their sources must have equal lengths");

		Map<String, LanguageRange> originals = new HashMap<>();
		Map<String, String> aliases = new HashMap<>();
		for (int index = 0; index < ranges.size(); ++index) {
			LanguageRange range = ranges.get(index);
			String tag = range.getRange();
			if (originals.containsKey(tag) || aliases.containsKey(tag))
				throw new IllegalArgumentException("Parsed language ranges must be unique");
			String source = sources[index];
			if (source == null) {
				originals.put(tag, range);
			} else {
				LanguageRange original = originals.get(source);
				if (original == null || Double.compare(original.getWeight(), range.getWeight()) != 0)
					throw new IllegalArgumentException("An alias requires an earlier original range with the same weight");
				aliases.put(tag, source);
			}
		}
		return of(ranges, aliases);
	}

	// On JDK 9 and 11 LanguageRange.equals compares the lazy hash caches. Compare the immutable
	// fields so hashing a caller's range cannot change construction, equality or a serialized match.
	static boolean sameRange(@Nullable LanguageRange left, @Nullable LanguageRange right) {
		return left == right || (left != null && right != null && left.getRange().equals(right.getRange())
				&& Double.compare(left.getWeight(), right.getWeight()) == 0);
	}

	static int indexOfRange(List<LanguageRange> ranges, LanguageRange target) {
		for (int index = 0; index < ranges.size(); ++index)
			if (sameRange(ranges.get(index), target))
				return index;
		return -1;
	}

	static boolean samePreferences(@Nullable List<LanguageRange> left, @Nullable List<LanguageRange> right) {
		if (left == right)
			return true;
		if (left == null || right == null || left.size() != right.size())
			return false;
		for (int index = 0; index < left.size(); ++index)
			if (!sameRange(left.get(index), right.get(index)))
				return false;
		return aliasSourcesOf(left).equals(aliasSourcesOf(right));
	}

	static int rangeHash(@Nullable LanguageRange range) {
		return range == null ? 0 : 31 * range.getRange().hashCode() + Double.hashCode(range.getWeight());
	}

	static int preferencesHash(@Nullable List<LanguageRange> ranges) {
		if (ranges == null)
			return 0;
		int hash = 1;
		for (LanguageRange range : ranges)
			hash = 31 * hash + rangeHash(range);
		return 31 * hash + aliasSourcesOf(ranges).hashCode();
	}

	static List<LanguageRange> snapshot(List<LanguageRange> ranges) {
		if (ranges instanceof ParsedLanguageRanges)
			return ranges;
		List<LanguageRange> copy = new ArrayList<>(ranges.size());
		for (LanguageRange range : ranges)
			copy.add(Objects.requireNonNull(range));
		return Collections.unmodifiableList(copy);
	}

	static List<LanguageRange> parseWithJdk(String header) {
		List<LanguageRange> parsed = LanguageRange.parse(header);
		if (parsed.size() < 2)
			return Collections.unmodifiableList(parsed);

		String normalized = header.replace(" ", "").toLowerCase(Locale.ROOT);
		if (normalized.startsWith("accept-language:"))
			normalized = normalized.substring("accept-language:".length());
		Set<String> seen = new HashSet<>();
		Map<String, String> sources = new HashMap<>();
		for (String member : normalized.split(",")) {
			int weight = member.indexOf(";q=");
			String source = weight < 0 ? member : member.substring(0, weight);
			if (seen.add(source))
				for (LanguageRange alias : LanguageRange.parse(source))
					if (seen.add(alias.getRange()))
						sources.put(alias.getRange(), source);
		}
		return of(parsed, sources);
	}

	@Override
	public LanguageRange get(int index) {
		return ranges.get(index);
	}

	@Override
	public int size() {
		return ranges.size();
	}
}
