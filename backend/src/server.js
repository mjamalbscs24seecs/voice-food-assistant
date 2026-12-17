require('dotenv').config();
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
