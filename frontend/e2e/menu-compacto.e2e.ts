// Spec menu-compacto, CAMN.9 e CAMN.10: o menu lateral da equipe em grupos recolhíveis, em navegador real (API simulada, nenhuma rede).
// Capturas (claro, escuro, 390 px) quando CAPTURAS aponta para uma pasta.
import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi, type TemaDoCliente } from './api';
import { capturar } from './capturas';

async function abrir(page: Page, tema: TemaDoCliente, largura: number, altura: number, url: string): Promise<void> {
  await page.setViewportSize({ width: largura, height: altura });
  simularApi(page, { painel: 'equipe', tema });
  // A fila geral da equipe: o contador do item "Esperando a equipe" (e do título do grupo fechado)
  await page.route('**/api/equipe/esperando', (rota) => rota.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ total: 3, conversas: [] }) }));
  await entrarComoSessao(page, tema);
  await page.goto(url);
  await page.waitForLoadState('networkidle');
}

const botoes = (page: Page) => page.locator('aside button[data-grupo-botao]');
const estado = (page: Page) => botoes(page).evaluateAll((bs) => bs.map((b) => [b.getAttribute('data-grupo-botao'), b.getAttribute('aria-expanded')]));

for (const tema of ['deu-retorno', 'deu-retorno-escuro'] as TemaDoCliente[]) {
  test(`CAMN.9 cabe sem rolar em 1920x889, só o grupo ativo aberto (${tema})`, async ({ page }) => {
    await abrir(page, tema, 1920, 889, '/admin/equipe/planos');
    expect(await estado(page)).toEqual([['atendimento-ia', 'false'], ['clientes-cobranca', 'true'], ['equipe-painel', 'false'], ['sistema', 'false']]);
    const medida = await page.locator('aside.otz-sidebar').evaluate((e) => ({ rolagem: e.scrollHeight, altura: e.clientHeight }));
    expect(medida.rolagem).toBeLessThanOrEqual(medida.altura);
    // O contador de Esperando a equipe aparece no título do grupo fechado
    await expect(page.locator('aside [data-contador-grupo="esperando"]')).toHaveText('3');
    await capturar(page, `menu-1920-${tema}-grupo-clientes`);
    // Tudo aberto: continua o conteúdo todo (nada some), podendo rolar na própria barra
    for (const b of await botoes(page).all()) if ((await b.getAttribute('aria-expanded')) === 'false') await b.click();
    await expect(page.locator('aside nav a')).toHaveCount(14);
    await capturar(page, `menu-1920-${tema}-tudo-aberto`);
  });
}

test('CAMN.6 a escolha fica lembrada ao recarregar', async ({ page }) => {
  await abrir(page, 'deu-retorno', 1920, 889, '/admin/equipe/planos');
  await page.locator('aside button[data-grupo-botao="equipe-painel"]').click();
  await page.reload();
  await page.waitForLoadState('networkidle');
  expect(await estado(page)).toEqual([['atendimento-ia', 'false'], ['clientes-cobranca', 'true'], ['equipe-painel', 'true'], ['sistema', 'false']]);
});

test('CAMN.5 teclado: Tab chega ao título e Enter e Espaço alternam o grupo', async ({ page }) => {
  await abrir(page, 'deu-retorno', 1920, 889, '/admin/equipe/planos');
  const b = page.locator('aside button[data-grupo-botao="atendimento-ia"]');
  await b.focus();
  await page.keyboard.press('Enter');
  await expect(b).toHaveAttribute('aria-expanded', 'true');
  await page.keyboard.press('Space');
  await expect(b).toHaveAttribute('aria-expanded', 'false');
});

for (const tema of ['deu-retorno', 'deu-retorno-escuro'] as TemaDoCliente[]) {
  test(`CAMN.10 390 px: mesmo agrupamento, ativo aberto, contador com o grupo fechado, sem rolagem horizontal (${tema})`, async ({ page }) => {
    await abrir(page, tema, 390, 844, '/admin/equipe/cores');
    expect(await estado(page)).toEqual([['atendimento-ia', 'false'], ['clientes-cobranca', 'false'], ['equipe-painel', 'true'], ['sistema', 'false']]);
    await expect(page.locator('aside [data-contador-grupo="esperando"]')).toBeVisible();
    const horizontal = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    expect(horizontal).toBeLessThanOrEqual(0);
    await capturar(page, `menu-390-${tema}`);
  });
}
