// Ficha do cliente (equipe): e-mail e nome compridos ficam dentro do cartão, e o cartão "Conta" ocupa a linha inteira, sem vão ao lado. Navegador real, API simulada (nenhuma rede).
import { expect, test } from '@playwright/test';
import { entrarComoSessao, simularApi } from './api';
import { capturar } from './capturas';
import { exemplo } from './dados/exemplos';

const CAMINHO = '/api/equipe/suporte/clientes/1';
const EMAILS = { comum: 'recepcaoexemplo1719@exemplo.invalid', longo: `${'atendimentofinanceiro'.repeat(5)}@exemplo.invalid` };

for (const [tipo, email] of Object.entries(EMAILS)) {
  for (const largura of [1920, 1600, 1366, 1024, 768, 390]) {
    test(`o e-mail ${tipo} fica dentro do cartão Conta (${largura}px)`, async ({ page }) => {
      await page.setViewportSize({ width: largura, height: 900 });
      simularApi(page, { painel: 'equipe', tema: 'deu-retorno' });
      const ficha = exemplo(CAMINHO, new URLSearchParams()) as { conta: object };
      await page.route(`**${CAMINHO}`, (r) =>
        r.fulfill({ json: { ...ficha, conta: { ...ficha.conta, razao_social: email.split('@')[0], email_cobranca: email } } }));
      await entrarComoSessao(page, 'deu-retorno');
      await page.goto('/admin/equipe/clientes/1');
      const cartao = page.locator('[data-bloco="conta"]');
      await expect(cartao.locator('[data-email]')).toHaveText(email);
      await cartao.scrollIntoViewIfNeeded();
      await capturar(page, `ficha-conta-${tipo}-${largura}`);
      // Mede o texto de cada valor (pode vazar da caixa dele) contra a borda do cartão, em todos os cartões da ficha
      const vazando = await page.locator('.ficha__grade > .otz-card dd').evaluateAll((dds) =>
        dds.flatMap((dd) => {
          const texto = document.createRange();
          texto.selectNodeContents(dd);
          const sobra = texto.getBoundingClientRect().right - dd.closest('.otz-card')!.getBoundingClientRect().right;
          return sobra > 0 ? [`${dd.textContent}: ${Math.round(sobra)}px`] : [];
        }));
      expect(vazando).toEqual([]);
      const larguras = await cartao.evaluate((c) => [c.getBoundingClientRect().width, c.parentElement!.getBoundingClientRect().width]);
      expect(Math.abs(larguras[0] - larguras[1])).toBeLessThanOrEqual(1);
      // Na tela larga o e-mail comum fica numa linha só
      if (tipo === 'comum' && largura >= 768) {
        const linhas = await cartao.locator('[data-email]').evaluate((dd) => { const t = document.createRange(); t.selectNodeContents(dd); return t.getClientRects().length; });
        expect(linhas).toBe(1);
      }
    });
  }
}
