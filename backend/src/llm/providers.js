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

const providers = {
  async gemini(userMessage, timeoutMs) {
    const key = requireKey('GEMINI_API_KEY');
    const model = process.env.GEMINI_MODEL || 'gemini-flash-latest';
    const data = await postJson(
      `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`,
      { 'x-goog-api-key': key },
      {
        systemInstruction: { parts: [{ text: SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: userMessage }] }],
        generationConfig: { temperature: 0, responseMimeType: 'application/json', responseSchema: GEMINI_SCHEMA }
      },
      timeoutMs
    );
    const parts = data?.candidates?.[0]?.content?.parts || [];
    return parts.filter((p) => !p.thought && p.text).map((p) => p.text).join('');
  },

  async claude(userMessage, timeoutMs) {
    const key = requireKey('ANTHROPIC_API_KEY');
    const data = await postJson(
      'https://api.anthropic.com/v1/messages',
      { 'x-api-key': key, 'anthropic-version': '2023-06-01' },
      {
        model: process.env.CLAUDE_MODEL || 'claude-haiku-5-5',
        max_tokens: 1024,
        system: SYSTEM_PROMPT,
        messages: [{ role: 'user', content: userMessage }]
      },
      timeoutMs
    );
    return (data.content || []).filter((b) => b.type === 'text').map((b) => b.text).join('');
  },

  async openai(userMessage, timeoutMs) {
    const key = requireKey('OPENAI_API_KEY');
    const data = await postJson(
      'https://api.openai.com/v1/chat/completions',
      { authorization: `Bearer ${key}` },
      {
        model: process.env.OPENAI_MODEL || 'gpt-4.1-mini',
        response_format: { type: 'json_object' },
        messages: [
          { role: 'system', content: SYSTEM_PROMPT },
          { role: 'user', content: userMessage }
        ]
      },
      timeoutMs
    );
    return data?.choices?.[0]?.message?.content || '';
  }
};

module.exports = { providers };
