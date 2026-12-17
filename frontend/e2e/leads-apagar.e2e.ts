// Correção do "Apagar" da tela de leads (Spec LD): o menu "…" abria dentro da rolagem da tabela e o botão ficava
// cortado, sem aparecer. Agora é um botão direto na linha. Navegador real, API simulada (nenhuma rede).
import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi } from './api';
import { capturar } from './capturas';

async function abrir(page: Page, largura: number, altura: number): Promise<void> {
  await page.setViewportSize({ width: largura, height: altura });
  simularApi(page, { painel: 'equipe', tema: 'deu-retorno' });
  await entrarComoSessao(page, 'deu-retorno');
  await page.goto('/admin/equipe/leads');
  await page.waitForLoadState('networkidle');
}

for (const [largura, altura] of [[1920, 889], [1366, 768], [390, 844]] as const) {
  test(`Apagar aparece inteiro, sem rolar a tabela, e abre a confirmação (${largura}px)`, async ({ page }) => {
    await abrir(page, largura, altura);
    const botao = page.locator('[data-apagar]').first();
    await expect(botao).toBeVisible();
    await expect(botao).toHaveAccessibleName('Apagar o lead Ana Exemplo');
    // Sem rolar nada: o centro do botão é o próprio botão (nada cortado nem por cima)
    const noCentro = await botao.evaluate((b) => {
      const r = b.getBoundingClientRect();
      const no = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
      return no === b || b.contains(no);
    });
    if (largura === 390) await botao.scrollIntoViewIfNeeded(); // no celular a linha vira cartão e a página rola
    else expect(noCentro).toBe(true);
    const rolagem = await page.locator('.otz-tabela-rolagem').evaluate((e) => ({ x: e.scrollLeft, y: e.scrollTop }));
    await capturar(page, `leads-apagar-${largura}`);
    await botao.click();
    await expect(page.getByText('Apagar o lead Ana Exemplo?')).toBeVisible();
    expect(await page.locator('.otz-tabela-rolagem').evaluate((e) => ({ x: e.scrollLeft, y: e.scrollTop }))).toEqual(rolagem);
  });
}
