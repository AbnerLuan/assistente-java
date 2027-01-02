// Spec UXC1: portal do cliente em navegador real (API simulada, dados fictícios). Menu "Mais opções" dentro da tela, tabelas em lista no celular,
// período das faltas, campo do apelido, Salvar da agenda e acessibilidade. Capturas quando CAPTURAS aponta para uma pasta.
import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi, type Cenario } from './api';
import { capturar } from './capturas';

const TELAS = [
  [1440, 900],
  [390, 844],
] as const;

const BLOQUEIOS = [
  { numero_id: 1, jid: '5511900000001@s.whatsapp.net', motivo: 'Pediu por mensagem para não receber mais', criado_em: '2026-12-01T10:00:00' },
  { numero_id: 1, jid: '5511900000002@s.whatsapp.net', motivo: null, criado_em: '2026-12-03T10:00:00' },
];
const LOTE = {
  id: 1, numero_id: 1, numero_apelido: 'Recepção', nome: 'Aviso de horário de fim de ano', estado: 'em_andamento', pausa_motivo: null, proximo_envio_em: '2027-01-02T15:30:00',
  intervalo_min_s: 60, intervalo_max_s: 120, janela_inicio: '09:00', janela_fim: '18:00', falhas_seguidas: 0, login: 'paula', criado_em: '2027-01-02T09:00:00', encerrado_em: null,
  total: 3, contagens: { enviado: 1, pendente: 2 }, texto: 'Olá, este é um aviso de exemplo.', proxima_pagina: null,
  itens: [
    { ordem: 0, telefone: '5511900000011', estado: 'enviado', motivo: null, tentativas: 1, conversa_id: 1, enviado_em: '2027-01-02T09:05:00' },
    { ordem: 1, telefone: '5511900000012', estado: 'pendente', motivo: null, tentativas: 0, conversa_id: null, enviado_em: null },
    { ordem: 2, telefone: '5511900000013', estado: 'falhou', motivo: 'sem_whatsapp', tentativas: 3, conversa_id: null, enviado_em: null },
  ],
};
const TERMO = { documento: 'termo-de-risco-da-conexao', titulo: 'Termo de conexão', versao: '1', sha256: 'abc', exige_novo_aceite: false };

const responder = (corpo: unknown) => ({ status: 200, contentType: 'application/json', body: JSON.stringify(corpo) });

async function abrir(page: Page, caminho: string, largura: number, altura: number, painel: Cenario['painel'] = 'cliente'): Promise<void> {
  await page.setViewportSize({ width: largura, height: altura });
  simularApi(page, { painel, tema: 'deu-retorno' });
  await page.route('**/api/atendimento/numeros/*/bloqueios', (r) => r.fulfill(responder(BLOQUEIOS)));
  await page.route('**/api/atendimento/numeros/*/ignorados', (r) => r.fulfill(responder([{ numero_id: 1, contato: '5511900000003', apelido: 'Fornecedor Exemplo', criado_em: '2026-12-01T10:00:00' }])));
  await page.route('**/api/atendimento/envios/1**', (r) => r.fulfill(responder(LOTE)));
  await page.route('**/api/conta/termos', (r) => r.fulfill(responder([TERMO])));
  await page.route('**/api/conta/aceites', (r) => r.fulfill(responder([{ documento: TERMO.documento, versao: '1', aceito_em: '2026-12-01T10:00:00', origem: 'painel' }])));
  await entrarComoSessao(page);
  await page.goto(`/admin${caminho}`);
  await page.waitForLoadState('networkidle');
}

// Contêineres roláveis que de fato rolam na horizontal
const rolando = (page: Page) =>
  page.evaluate(() =>
    Array.from(document.querySelectorAll<HTMLElement>('.otz-tabela-rolagem'))
      .filter((e) => e.scrollWidth > e.clientWidth + 1)
      .map((e) => ({ foco: e.tabIndex === 0, nome: e.getAttribute('aria-label') ?? e.getAttribute('aria-labelledby'), dentro: (e.querySelector('table, [data-mapa-visual]')?.getAttribute('aria-label') ?? e.firstElementChild?.className ?? '') })),
  );

// 720, 768 e 1100: os botões do topo quebram de linha; o menu tem de caber na área do conteúdo (ao lado do menu lateral) nas duas posições do botão
for (const [largura, altura] of [
  [390, 844],
  [720, 900],
  [768, 900],
  [1100, 900],
  [1440, 900],
] as const) {
  test(`CAUXC1.1 menu "Mais opções" cabe na área do conteúdo em ${largura}x${altura}`, async ({ page }) => {
    await abrir(page, '/cliente/conversas/1', largura, altura);
    await page.locator('[data-mais-opcoes]').click();
    const menu = page.locator('[data-mais-opcoes-menu]');
    await expect(menu).toBeVisible();
    await capturar(page, `conversa-mais-opcoes-${largura}x${altura}`);
    const r = (await menu.boundingBox())!;
    const area = (await page.locator('main.cliente-conteudo').boundingBox())!;
    const botao = (await page.locator('[data-mais-opcoes]').boundingBox())!;
    console.log(`${largura}: conteúdo ${Math.round(area.x)}-${Math.round(area.x + area.width)}, botão ${Math.round(botao.x)}-${Math.round(botao.x + botao.width)} y=${Math.round(botao.y)}, menu ${Math.round(r.x)}-${Math.round(r.x + r.width)}`);
    expect(r.x).toBeGreaterThanOrEqual(area.x);
    expect(r.x + r.width).toBeLessThanOrEqual(area.x + area.width);
    // Continua ligado ao botão: encostado embaixo dele e com a mesma borda direita
    expect(Math.abs(r.x + r.width - (botao.x + botao.width))).toBeLessThan(2);
    expect(r.y - (botao.y + botao.height)).toBeLessThan(16);
    // Nada por cima do começo nem do fim do menu
    for (const [x, y] of [
      [r.x + 12, r.y + 12],
      [r.x + r.width - 12, r.y + r.height - 12],
    ])
      expect(await page.evaluate(([px, py]) => !!document.elementFromPoint(px, py)?.closest('[data-mais-opcoes-menu]'), [x, y] as const)).toBe(true);
  });
}

const LISTAS = [
  { nome: 'espera', caminho: '/cliente/agenda/espera', tabela: '[data-servico] table', acao: '[data-tirar]' },
  { nome: 'envios', caminho: '/cliente/envio-em-massa', tabela: 'table', acao: '[data-lote] a' },
  { nome: 'envio-detalhe', caminho: '/cliente/envio-em-massa/1', tabela: 'table', acao: '[data-ver-conversa]' },
  { nome: 'faltas', caminho: '/cliente/agenda/faltas', tabela: '[data-por-servico]', acao: null },
  { nome: 'ignorados', caminho: '/cliente/numeros-ignorados', tabela: '[data-bloqueados] table', acao: null },
  { nome: 'indicadores', caminho: '/cliente/indicadores', tabela: '[data-bloco="por-dia"] table, [data-bloco="motivos"] table, [data-bloco="agenda"] table, [data-bloco="por-atendente"] table', acao: null },
] as const;

const ROLAGENS: Record<string, { seletor: string; nome: string }[]> = {
  faltas: [{ seletor: '.otz-tabela-rolagem:has([data-por-servico])', nome: 'Tabela de faltas por serviço' }],
  ignorados: [{ seletor: '[data-bloqueados] .otz-tabela-rolagem', nome: 'Tabela de quem pediu para não ser atendido' }],
  indicadores: [{ seletor: '[data-bloco="por-dia"] .otz-tabela-rolagem', nome: 'Tabela de conversas por dia' }],
};

for (const tela of LISTAS) {
  for (const [largura, altura] of TELAS) {
    test(`CAUXC1.2/.3 ${tela.nome} em ${largura}x${altura}`, async ({ page }) => {
      await abrir(page, tela.caminho, largura, altura);
      const tabelas = page.locator(tela.tabela);
      await expect(tabelas.first()).toBeVisible();
      await capturar(page, `${tela.nome}-${largura}x${altura}`);
      await tabelas.first().scrollIntoViewIfNeeded();
      await capturar(page, `${tela.nome}-${largura}x${altura}-tabela`);
      // Toda rolagem que de fato rola recebe foco e tem nome
      expect((await rolando(page)).filter((e) => !e.foco || !e.nome)).toEqual([]);
      for (const { seletor, nome } of ROLAGENS[tela.nome] ?? []) {
        const rolagem = page.locator(seletor);
        await expect(rolagem).toHaveAttribute('tabindex', '0');
        await expect(rolagem).toHaveAttribute('role', 'region');
        await expect(rolagem).toHaveAttribute('aria-label', nome);
      }
      const displays = await tabelas.evaluateAll((ts) => ts.map((t) => getComputedStyle(t.querySelector('tbody tr')!).display));
      if (largura > 700) {
        expect(displays.every((d) => d === 'table-row')).toBe(true);
        return;
      }
      expect(displays.every((d) => d === 'block')).toBe(true);
      expect(await tabelas.evaluateAll((ts) => ts.map((t) => t.scrollWidth - t.parentElement!.clientWidth))).toEqual((await tabelas.all()).map(() => 0));
      // A semântica de tabela continua na árvore de acessibilidade
      expect(await page.getByRole('table').count()).toBeGreaterThan(0);
      expect(await page.getByRole('columnheader').count()).toBeGreaterThan(0);
      expect(await page.getByRole('cell').count()).toBeGreaterThan(0);
      if (tela.acao) {
        const r = (await page.locator(tela.acao).first().boundingBox())!;
        expect(r.x).toBeGreaterThanOrEqual(0);
        expect(r.x + r.width).toBeLessThanOrEqual(largura);
      }
    });
  }
}

test('CAUXC1.4 "Personalizado" cabe no botão do período', async ({ page }) => {
  for (const [largura, altura] of [...TELAS, [360, 780]] as const) {
    await abrir(page, '/cliente/agenda/faltas', largura, altura);
    await capturar(page, `faltas-periodo-${largura}x${altura}`);
    const sobra = await page.locator('[data-periodos] button').evaluateAll((bs) => bs.map((b) => b.scrollWidth - b.clientWidth));
    expect(sobra, `${largura}px`).toEqual([0, 0, 0, 0]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
  }
});

for (const [largura, altura] of TELAS) {
  test(`CAUXC1.5 o apelido do número tem borda em ${largura}x${altura}`, async ({ page }) => {
    await abrir(page, '/cliente/whatsapp', largura, altura);
    const campo = page.locator('[data-apelido-novo]');
    await campo.scrollIntoViewIfNeeded();
    await capturar(page, `whatsapp-apelido-${largura}x${altura}`);
    const bordas = await campo.evaluate((e) => {
      const s = getComputedStyle(e);
      return [s.borderTopStyle, s.borderLeftStyle, s.borderRightStyle, s.borderBottomStyle];
    });
    expect(bordas).toEqual(['solid', 'solid', 'solid', 'solid']);
  });

  test(`CAUXC1.6 "Salvar" da agenda começa desativado em ${largura}x${altura}`, async ({ page }) => {
    await abrir(page, '/cliente/agenda/configurar', largura, altura);
    const salvar = page.locator('[data-salvar]');
    await expect(salvar).toBeVisible();
    await salvar.scrollIntoViewIfNeeded();
    await capturar(page, `configurar-agenda-${largura}x${altura}`);
    await expect(salvar).toBeDisabled();
  });
}

test('CAUXC1.7 aria-controls só para quem existe (equipe)', async ({ page }) => {
  await abrir(page, '/cliente/equipe', 390, 844);
  await expect(page.locator('[data-abrir-convite]')).toBeVisible();
  const quebrados = await page.evaluate(() => Array.from(document.querySelectorAll('main [aria-controls]')).map((e) => e.getAttribute('aria-controls')!).filter((id) => !document.getElementById(id)));
  expect(quebrados).toEqual([]);
});

test('CAUXC1.8 o mapa de horas rola com foco, nome e sinal visível', async ({ page }) => {
  await abrir(page, '/cliente/indicadores', 390, 844);
  const rolagem = page.locator('[data-mapa-rolagem]');
  await rolagem.scrollIntoViewIfNeeded();
  await capturar(page, 'indicadores-mapa-390x844');
  await rolagem.focus();
  await expect(rolagem).toBeFocused();
  await expect(page.getByRole('region', { name: /mapa de horas/i })).toBeVisible();
  await expect(page.locator('[data-mapa-dica]')).toBeVisible();
  await page.keyboard.press('ArrowRight');
  await expect.poll(() => rolagem.evaluate((e) => e.scrollLeft)).toBeGreaterThan(0);
});

// A operação (adm) usa os mesmos componentes: a tabela continua tabela no celular. As capturas servem de comparação antes/depois.
for (const [nome, caminho] of [
  ['adm-envios', '/atendimento/envios'],
  ['adm-indicadores', '/atendimento/indicadores'],
] as const) {
  test(`CAUXC1.9 ${nome} sem mudança`, async ({ page }) => {
    await abrir(page, caminho, 390, 844, 'equipe');
    await expect(page.locator('table').first()).toBeAttached();
    await capturar(page, `${nome}-390x844`);
    if (nome === 'adm-envios') expect(await page.locator('tbody tr').first().evaluate((e) => getComputedStyle(e).display)).toBe('table-row');
    await expect(page.locator('[data-mapa-dica]')).toHaveCount(0);
  });
}
