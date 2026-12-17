// Small text helpers shared by the matcher and the keyword parser.

function normalize(s) {
  return String(s || '')
    .toLowerCase()
    .replace(/[’']/g, '')
    .replace(/[^a-z0-9؀-ۿ\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function tokens(s) {
  const n = normalize(s);
  return n ? n.split(' ') : [];
}

// Very light stemming so "burgers" matches "burger" and "fries" matches "fry".
function stem(t) {
  if (t.length > 4 && t.endsWith('ies')) return t.slice(0, -3) + 'y';
  if (t.length > 3 && t.endsWith('s') && !t.endsWith('ss')) return t.slice(0, -1);
  return t;
}

function levenshtein(a, b) {
  if (a === b) return 0;
  const dp = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    let prev = dp[0];
    dp[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const tmp = dp[j];
      dp[j] = Math.min(dp[j] + 1, dp[j - 1] + 1, prev + (a[i - 1] === b[j - 1] ? 0 : 1));
      prev = tmp;
    }
  }
  return dp[b.length];
}

// Tokens are "close" if equal after stemming, or one typo apart for longer words
// (speech recognition often gives "zingar" for "zinger").
function closeTokens(a, b) {
  const sa = stem(a);
  const sb = stem(b);
  if (sa === sb) return true;
  const len = Math.min(sa.length, sb.length);
  return len >= 5 && levenshtein(sa, sb) <= 1;
}

module.exports = { normalize, tokens, stem, levenshtein, closeTokens };
