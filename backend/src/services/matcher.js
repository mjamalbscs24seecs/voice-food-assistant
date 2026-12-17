// Resolves a spoken item phrase ("zinger burgers", "burger", "coke") to menu items.
const { normalize, tokens, closeTokens } = require('./text');

// Words that never identify an item by themselves.
const NOISE = new Set([
  'the', 'a', 'an', 'of', 'to', 'ko', 'se', 'ka', 'ki', 'ke', 'wala', 'wali', 'wale', 'please', 'plz',
  'my', 'mera', 'meri', 'mere', 'one', 'more', 'extra', 'bhi', 'and', 'aur', 'with', 'some', 'any'
]);

const SIZE_WORDS = new Set(['large', 'big', 'bara', 'bada', 'bari', 'badi', 'small', 'regular', 'chota', 'choti']);

function phrasesFor(item) {
  return [item.name, ...(item.aliases || [])].map(normalize).filter(Boolean);
}

function phraseInQuery(phrase, qTokens) {
  const p = phrase.split(' ');
  for (let i = 0; i + p.length <= qTokens.length; i++) {
    if (p.every((t, k) => closeTokens(t, qTokens[i + k]))) return true;
  }
  return false;
}

/**
 * Returns { status: 'match' | 'ambiguous' | 'none', item?, candidates? }.
 * preferIds: item ids to prefer when several match (e.g. items already in the cart).
 */
function matchItem(query, items, preferIds = []) {
  const qTokens = tokens(query).filter((t) => !NOISE.has(t));
  if (qTokens.length === 0) return { status: 'none', candidates: [] };

  // 1. Whole name or alias spoken ("zinger burger", "coke"). Longest phrase wins.
  let best = [];
  let bestLen = 0;
  for (const item of items) {
    for (const phrase of phrasesFor(item)) {
      if (phraseInQuery(phrase, qTokens)) {
        const len = phrase.split(' ').length;
        if (len > bestLen) {
          best = [item];
          bestLen = len;
        } else if (len === bestLen && !best.includes(item)) {
          best.push(item);
        }
      }
    }
  }

  // 2. Otherwise, items sharing the most words with the query ("burger" -> all burgers).
  if (best.length === 0) {
    let bestScore = 0;
    for (const item of items) {
      const itemTokens = phrasesFor(item).join(' ').split(' ');
      const score = qTokens.filter((q) => itemTokens.some((t) => closeTokens(q, t))).length;
      if (score > bestScore) {
        best = [item];
        bestScore = score;
      } else if (score === bestScore && score > 0) {
        best.push(item);
      }
    }
  }

  if (best.length === 0) return { status: 'none', candidates: [] };
  // Unless a size was said, don't offer "Large ..." variants alongside the regular ones.
  if (best.length > 1 && !qTokens.some((t) => SIZE_WORDS.has(t))) {
    const regular = best.filter((i) => i.size !== 'large');
    if (regular.length) best = regular;
  }
  if (best.length > 1 && preferIds.length) {
    const preferred = best.filter((i) => preferIds.includes(i._id));
    if (preferred.length === 1) return { status: 'match', item: preferred[0] };
    if (preferred.length > 1) best = preferred;
  }
  if (best.length === 1) return { status: 'match', item: best[0] };
  return { status: 'ambiguous', candidates: best };
}

// Ordinals for answering "which one?" questions: "the first one", "doosra wala".
const ORDINALS = {
  first: 0, pehla: 0, pehli: 0, pehle: 0, '1st': 0,
  second: 1, doosra: 1, dusra: 1, doosri: 1, dusri: 1, '2nd': 1,
  third: 2, teesra: 2, tisra: 2, teesri: 2, '3rd': 2,
  fourth: 3, chotha: 3, chautha: 3, '4th': 3,
  last: -1, aakhri: -1, akhri: -1
};

/** Picks one of the clarification candidates from a reply like "zinger" or "the second one". */
function pickCandidate(reply, candidates) {
  const m = matchItem(reply, candidates);
  if (m.status === 'match') return m.item;
  for (const t of tokens(reply)) {
    if (t in ORDINALS) {
      const idx = ORDINALS[t] < 0 ? candidates.length - 1 : ORDINALS[t];
      return candidates[idx] || null;
    }
  }
  return null;
}

module.exports = { matchItem, pickCandidate, ORDINALS };
