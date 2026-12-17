// Chooses the interpreter (language model or keyword rules) and handles fallback.
const { providers } = require('./providers');
const { buildUserMessage, parseModelJson } = require('./prompt');
const { interpretWithRules } = require('./rules');

/**
 * ctx: { transcript, restaurant, cart, lastItemId, pending }
 * Returns { intent, actions, language, source, fallbackReason? }
 */
async function interpret(ctx) {
  const provider = (process.env.LLM_PROVIDER || 'rules').toLowerCase();
  if (provider === 'rules' || !providers[provider]) {
    return interpretWithRules(ctx.transcript, ctx);
  }
  const timeoutMs = Number(process.env.LLM_TIMEOUT_SECONDS || 12) * 1000;
  try {
    const raw = await providers[provider](buildUserMessage(ctx), timeoutMs);
    return { ...parseModelJson(raw), source: provider };
  } catch (err) {
    console.warn(`[llm] ${provider} failed: ${err.message}`);
    if (String(process.env.LLM_FALLBACK_TO_RULES || 'true') === 'false') throw err;
    return { ...interpretWithRules(ctx.transcript, ctx), fallbackReason: err.message };
  }
}

module.exports = { interpret };
