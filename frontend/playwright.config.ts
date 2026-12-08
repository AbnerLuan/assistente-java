import { defineConfig, devices } from '@playwright/test';

// Spec vistoria X1/X2: testes em navegador real (Chromium) contra o build do painel (../static, base /admin/) servido por e2e/servidor.mjs.
// A API é toda simulada com page.route (e2e/api.ts): nenhuma rede, nenhum backend. Gere o build antes: npx ng build.
const PORTA = 4310;

export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.e2e.ts',
  // Uma coisa de cada vez: a esteira e o PC do dono têm pouca memória
  workers: 1,
  fullyParallel: false,
  retries: 0,
  timeout: 120_000,
  reporter: [['list']],
  use: {
    baseURL: `http://127.0.0.1:${PORTA}`,
    ...devices['Desktop Chrome'],
    locale: 'pt-BR',
    timezoneId: 'America/Sao_Paulo',
    trace: 'off',
  },
  projects: [{ name: 'chromium', use: { browserName: 'chromium' } }],
  webServer: {
    command: `node e2e/servidor.mjs ${PORTA}`,
    url: `http://127.0.0.1:${PORTA}/admin/`,
    reuseExistingServer: !process.env['CI'],
    timeout: 30_000,
  },
});
