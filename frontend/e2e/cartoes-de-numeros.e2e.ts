// Início e Indicadores do cliente: o texto dos cartões de números fica dentro de cada cartão. Navegador real, API simulada (nenhuma rede).
import { expect, test } from '@playwright/test';
import { entrarComoSessao, simularApi } from './api';
import { capturar } from './capturas';
import { exemplo } from './dados/exemplos';

const TELAS = {
  inicio: { api: '/api/cliente/inicio', pagina: '/admin/cliente' },
  indicadores: { api: '/api/cliente/indicadores', pagina: '/admin/cliente/indicadores' },
};
const CASOS = {
  // Cada tela usa só os campos que conhece
  zerado: { retomadas: { enviadas: 0, responderam: 0 }, proximos_passos: null },
  cheio: { primeira_resposta_mediana_s: 4800, espera_apos_transferencia: { mediana_s: 4800, amostras: 9 }, retomadas: { enviadas: 1480, responderam: 1120 }, proximos_passos: { pre_agendados: 130, marcados: 245 } },
};

for (const [tela, { api, pagina }] of Object.entries(TELAS)) for (const [caso, dados] of Object.entries(CASOS)) {
  for (const largura of [1920, 1600, 1366, 1024, 768, 390]) {
    test(`os números ficam dentro dos cartões (${tela}, ${caso}, ${largura}px)`, async ({ page }) => {
      await page.setViewportSize({ width: largura, height: 900 });
      simularApi(page, { painel: 'cliente', tema: 'deu-retorno' });
      const resposta = exemplo(api, new URLSearchParams()) as object;
      await page.route((u) => u.pathname === api, (r) => r.fulfill({ json: { ...resposta, ...dados } }));
      await entrarComoSessao(page, 'deu-retorno');
      await page.goto(pagina);
      const retomados = page.locator('[data-cartao="retomadas"]');
      await expect(retomados).toBeVisible();
      await retomados.scrollIntoViewIfNeeded();
      await capturar(page, `${tela}-cartoes-${caso}-${largura}`);
      // Mede o texto (pode vazar da caixa dele) contra a borda do cartão
      const vazando = await page.locator('.cliente-grade .otz-kpi p').evaluateAll((ps) =>
        ps.flatMap((p) => {
          const texto = document.createRange();
          texto.selectNodeContents(p);
          const sobra = texto.getBoundingClientRect().right - p.closest('.otz-kpi')!.getBoundingClientRect().right;
          return sobra > 0 ? [`${p.textContent}: ${Math.round(sobra)}px`] : [];
        }));
      expect(vazando).toEqual([]);
    });
  }
}
