// Spec AGM: a agenda no celular em navegador real (API simulada). Mede onde começa o primeiro compromisso, a rolagem horizontal, os alvos de toque, os painéis
// "Mais" e "Filtros" e os diálogos em 390 px. Capturas quando CAPTURAS aponta para uma pasta.
import { expect, test, type Locator, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi } from './api';
import { SEG_A_SAB_06_17, simularAgenda } from './agenda-simulada';
import { capturar } from './capturas';

function compromisso(id: number, hora: string, nome: string) {
  const dia = new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Sao_Paulo' }).format(
    new Date(),
  );
  return {
    id,
    inicio: `${dia}T${hora}:00-03:00`,
    fim: `${dia}T${hora.slice(0, 2)}:30:00-03:00`,
    data_local: dia,
    hora_local: hora,
    hora_fim_local: `${hora.slice(0, 2)}:30`,
    situacao: 'marcado',
    origem: 'painel',
    encaixe: false,
    servico: { id: 1, nome: 'Avaliação' },
    titulo: null,
    contato: { nome, telefone: null, conversa_id: null },
    recursos: [{ id: 1, tipo: 'profissional', nome: 'Ana Exemplo' }],
    observacao: null,
    pendente_ate: null,
    acoes: ['confirmar', 'mover', 'cancelar'],
  };
}

async function abrir(page: Page, largura: number, altura: number): Promise<void> {
  await page.setViewportSize({ width: largura, height: altura });
  simularApi(page, { painel: 'cliente', tema: 'deu-retorno' });
  await simularAgenda(page, { expediente: SEG_A_SAB_06_17 });
  await page.route('**/api/cliente/agenda/compromissos?**', (rota) =>
    rota.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify([
        compromisso(1, '09:00', 'Paula Exemplo'),
        compromisso(2, '11:00', 'Carlos Exemplo'),
      ]),
    }),
  );
  await entrarComoSessao(page);
  await page.goto('/admin/cliente/agenda');
  await page.waitForLoadState('networkidle');
  await page.waitForSelector('[data-marcar]');
}

async function caixa(alvo: Locator) {
  const r = await alvo.boundingBox();
  expect(r).not.toBeNull();
  return r!;
}

const semRolagemHorizontal = async (page: Page) =>
  expect(
    await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth),
  ).toBeLessThanOrEqual(0);

for (const [largura, altura] of [
  [360, 780],
  [390, 844],
] as const) {
  test(`CAGM.1, .2, .3, .6 em ${largura}x${altura}: o primeiro compromisso aparece cedo, sem rolagem horizontal`, async ({
    page,
  }) => {
    await abrir(page, largura, altura);
    await page.waitForSelector('[data-compromisso="1"]');
    await capturar(page, `agenda-${largura}x${altura}`);
    // Os controles (do título ao Dia/Semana/Lista e Filtros) terminam no primeiro terço de 390x844; o compromisso vem logo depois do título do dia
    const visoes = await caixa(page.locator('[data-visoes]'));
    const filtrosBotao = await caixa(page.locator('[data-filtros]'));
    const primeiro = await caixa(page.locator('[data-lista] [data-compromisso="1"]'));
    console.log(
      `${largura}x${altura}: controles terminam em y=${Math.round(visoes.y + visoes.height)}, primeiro compromisso em y=${Math.round(primeiro.y)}`,
    );
    expect(Math.abs(visoes.y - filtrosBotao.y)).toBeLessThan(8);
    expect(visoes.y + visoes.height).toBeLessThanOrEqual(844 / 3);
    expect(primeiro.y).toBeLessThanOrEqual(330);
    await semRolagemHorizontal(page);

    const navegacao = [
      page.locator('[data-anterior]'),
      page.locator('[data-hoje]'),
      page.locator('[data-data]'),
      page.locator('[data-proximo]'),
    ];
    const centros: number[] = [];
    for (const alvo of navegacao) {
      const r = await caixa(alvo);
      centros.push(r.y + r.height / 2);
    }
    expect(Math.max(...centros) - Math.min(...centros)).toBeLessThan(8);

    for (const alvo of [
      ...navegacao,
      page.locator('[data-marcar]'),
      page.locator('[data-mais]'),
      page.locator('[data-filtros]'),
      page.locator('[data-visao="lista"]'),
    ]) {
      const r = await caixa(alvo);
      expect(r.height).toBeGreaterThanOrEqual(44);
      expect(r.width).toBeGreaterThanOrEqual(44);
      expect(r.x + r.width).toBeLessThanOrEqual(largura);
    }
    for (const escondido of [
      '[data-bloquear]',
      '[data-espera]',
      '[data-faltas-link]',
      '[data-configurar]',
      '[data-filtro-quem]',
      '[data-periodo]',
      '[data-cancelados]',
    ]) {
      await expect(page.locator(escondido)).toBeHidden();
    }
  });
}

test('CAGM.4 e .5 em 360 px: "Mais" e "Filtros" pelo teclado, com foco, Esc e a contagem dos filtros', async ({
  page,
}) => {
  await abrir(page, 360, 780);
  const mais = page.locator('[data-mais]');
  await mais.focus();
  await page.keyboard.press('Enter');
  await expect(mais).toHaveAttribute('aria-expanded', 'true');
  await expect(page.locator('[data-bloquear]')).toBeFocused();
  for (const item of [
    '[data-bloquear]',
    '[data-espera]',
    '[data-faltas-link]',
    '[data-configurar]',
  ]) {
    const r = await caixa(page.locator(item));
    expect(r.height).toBeGreaterThanOrEqual(44);
    expect(r.x).toBeGreaterThanOrEqual(0);
    expect(r.x + r.width).toBeLessThanOrEqual(360);
  }
  await semRolagemHorizontal(page);
  await capturar(page, 'agenda-360-mais');
  await page.keyboard.press('Escape');
  await expect(mais).toHaveAttribute('aria-expanded', 'false');
  await expect(mais).toBeFocused();
  await expect(page.locator('[data-bloquear]')).toBeHidden();

  await mais.click();
  await page
    .locator('[data-periodo-atual]')
    .evaluate((e) => (e.parentElement as HTMLElement).click());
  await expect(mais).toHaveAttribute('aria-expanded', 'false');

  const filtros = page.locator('[data-filtros]');
  await filtros.click();
  await expect(filtros).toHaveAttribute('aria-expanded', 'true');
  await page.locator('[data-periodo]').selectOption('semana');
  await page.locator('[data-cancelados]').check();
  await expect(page.locator('[data-filtros-ativos]')).toHaveText('2');
  await semRolagemHorizontal(page);
  await capturar(page, 'agenda-360-filtros');
  await page.locator('[data-periodo]').focus();
  await page.keyboard.press('Escape');
  await expect(filtros).toHaveAttribute('aria-expanded', 'false');
  await expect(filtros).toBeFocused();
  await expect(page.locator('[data-periodo]')).toBeHidden();
});

test('CAGM.7 em 1366x768: tudo à vista, sem "Mais" nem "Filtros"', async ({ page }) => {
  await abrir(page, 1366, 768);
  await page.waitForSelector('[data-grade]');
  await capturar(page, 'agenda-1366x768');
  await expect(page.locator('[data-mais]')).toBeHidden();
  await expect(page.locator('[data-filtros]')).toBeHidden();
  for (const visivel of [
    '[data-marcar]',
    '[data-bloquear]',
    '[data-espera]',
    '[data-faltas-link]',
    '[data-configurar]',
    '[data-filtro-quem]',
  ])
    await expect(page.locator(visivel)).toBeVisible();
  await page.locator('[data-visao="lista"]').click();
  await expect(page.locator('[data-periodo]')).toBeVisible();
  await expect(page.locator('[data-cancelados]')).toBeVisible();
  await capturar(page, 'agenda-1366x768-lista');
});

for (const [nome, abridor, principal] of [
  ['marcar', '[data-marcar]', '[data-dialogo="marcar"] [data-marcar]'],
  ['bloquear', '[data-bloquear]', '[data-dialogo="bloquear"] [data-bloquear]'],
  [
    'detalhe',
    '[data-lista] [data-compromisso="1"]',
    '[data-dialogo="detalhe"] [data-acao="confirmar"]',
  ],
] as const) {
  test(`CAGM.8 em 390x844: diálogo de ${nome} cabe, rola por dentro e o botão principal é alcançável`, async ({
    page,
  }) => {
    await abrir(page, 390, 844);
    await page.waitForSelector('[data-compromisso="1"]');
    const botao = page.locator(abridor).first();
    if (!(await botao.isVisible())) await page.locator('[data-mais]').click();
    await botao.click();
    const janela = page.locator('dialog.janela-modal');
    await expect(janela).toBeVisible();
    await capturar(page, `agenda-390-dialogo-${nome}`);
    const r = await caixa(janela);
    expect(r.x).toBeGreaterThanOrEqual(0);
    expect(r.y).toBeGreaterThanOrEqual(0);
    expect(r.x + r.width).toBeLessThanOrEqual(390);
    expect(r.y + r.height).toBeLessThanOrEqual(844);
    expect(await janela.evaluate((e) => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0);
    const alvo = page.locator(principal);
    await alvo.scrollIntoViewIfNeeded();
    const b = await caixa(alvo);
    expect(b.y).toBeGreaterThanOrEqual(r.y);
    expect(b.y + b.height).toBeLessThanOrEqual(r.y + r.height);
    expect(b.height).toBeGreaterThanOrEqual(44);
    await capturar(page, `agenda-390-dialogo-${nome}-fim`);
  });
}
