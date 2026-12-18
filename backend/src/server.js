// Settings come from .env, or from settings.txt (same format) if you prefer a plain text file.
const path = require('path');
require('dotenv').config({ path: path.join(__dirname, '..', '.env') });
require('dotenv').config({ path: path.join(__dirname, '..', 'settings.txt') });
const { createStore } = require('./store');
const { createApp } = require('./app');

(async () => {
  const store = await createStore();
  const app = createApp(store);
  const port = Number(process.env.PORT || 3000);
  app.listen(port, '0.0.0.0', () => {
    console.log(`Voice food assistant backend on http://localhost:${port}`);
    console.log(`Language model: ${process.env.LLM_PROVIDER || 'rules'}`);
  });
})().catch((err) => {
  console.error('Failed to start:', err.message);
  process.exit(1);
});
