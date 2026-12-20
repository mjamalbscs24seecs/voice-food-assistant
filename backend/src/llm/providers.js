// Language model providers, called over plain HTTPS so no SDK is needed.
// API keys are read from the backend's environment and never sent to the phone.
const { SYSTEM_PROMPT, GEMINI_SCHEMA } = require('./prompt');

async function postJson(url, headers, body, timeoutMs) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(url, {
      method: 'POST',
      headers: { 'content-type': 'application/json', ...headers },
      body: JSON.stringify(body),
      signal: controller.signal
    });
    const text = await res.text();
    if (!res.ok) throw new Error(`HTTP ${res.status}: ${text.slice(0, 300)}`);
    return JSON.parse(text);
  } catch (err) {
    if (err.name === 'AbortError') throw new Error(`Timed out after ${timeoutMs / 1000}s`);
    throw err;
  } finally {
    clearTimeout(timer);
  }
}

function requireKey(name) {
  const key = process.env[name];
  if (!key) throw new Error(`${name} is not set in .env`);
  return key;
}

// Each provider takes (userMessage, timeoutMs, opts) where opts can override the
// system prompt and the Gemini response schema (used by the screen agent).
const providers = {
  async gemini(userMessage, timeoutMs, opts = {}) {
    const key = requireKey('GEMINI_API_KEY');
    // Try the configured model first, then fallbacks when Google says the model is busy (503),
    // rate-limited (429) or unavailable to this key (404 / "no longer available").
    const models = [process.env.GEMINI_MODEL || 'gemini-flash-latest',
      ...String(process.env.GEMINI_FALLBACK_MODELS || 'gemini-3.5-flash-lite,gemini-flash-lite-latest,gemini-flash-latest').split(',')]
      .map((m) => m.trim()).filter((m, i, a) => m && a.indexOf(m) === i);
    let lastErr;
    for (const attempt of models.flatMap((m) => [m, m])) { // each model gets one retry
      const model = attempt;
      try {
        const data = await postJson(
          `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`,
          { 'x-goog-api-key': key },
          {
            systemInstruction: { parts: [{ text: opts.system || SYSTEM_PROMPT }] },
            contents: [{ role: 'user', parts: [{ text: userMessage }] }],
            generationConfig: { temperature: 0, responseMimeType: 'application/json', responseSchema: opts.schema || GEMINI_SCHEMA }
          },
          timeoutMs
        );
        const parts = data?.candidates?.[0]?.content?.parts || [];
        return parts.filter((p) => !p.thought && p.text).map((p) => p.text).join('');
      } catch (err) {
        lastErr = err;
        if (!/HTTP (404|429|503)|no longer available|not found/i.test(err.message)) throw err;
        if (/HTTP 503/.test(err.message)) await new Promise((r) => setTimeout(r, 1200));
        console.warn(`[llm] gemini model ${model} unavailable, trying next: ${err.message.slice(0, 120)}`);
      }
    }
    throw lastErr;
  },

  async claude(userMessage, timeoutMs, opts = {}) {
    const key = requireKey('ANTHROPIC_API_KEY');
    const data = await postJson(
      'https://api.anthropic.com/v1/messages',
      { 'x-api-key': key, 'anthropic-version': '2023-06-01' },
      {
        model: process.env.CLAUDE_MODEL || 'claude-haiku-5-5',
        max_tokens: 1024,
        system: opts.system || SYSTEM_PROMPT,
        messages: [{ role: 'user', content: userMessage }]
      },
      timeoutMs
    );
    return (data.content || []).filter((b) => b.type === 'text').map((b) => b.text).join('');
  },

  async openai(userMessage, timeoutMs, opts = {}) {
    const key = requireKey('OPENAI_API_KEY');
    const data = await postJson(
      'https://api.openai.com/v1/chat/completions',
      { authorization: `Bearer ${key}` },
      {
        model: process.env.OPENAI_MODEL || 'gpt-4.1-mini',
        response_format: { type: 'json_object' },
        messages: [
          { role: 'system', content: opts.system || SYSTEM_PROMPT },
          { role: 'user', content: userMessage }
        ]
      },
      timeoutMs
    );
    return data?.choices?.[0]?.message?.content || '';
  }
};

module.exports = { providers };
