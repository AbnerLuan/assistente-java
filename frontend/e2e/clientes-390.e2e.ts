// Spec fix-clientes-390, CAC390.1 a CAC390.3: a lista de clientes da equipe em 390 px não passa da largura da tela (cartões inteiros, inclusive com nome longo),
// e a 1920 continua a tabela de sempre. Capturas (claro e escuro) quando CAPTURAS aponta para uma pasta.
import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi, type TemaDoCliente } from './api';
import { capturar } from './capturas';

const NOME_LONGO = 'Clínica de Estética e Bem-Estar Doutora Maria Aparecida de Albuquerque Montenegro Sobrinho';
const NOME_SEM_QUEBRA = 'ClinicaDeEsteticaEBemEstarDoutoraMariaAparecidaDeAlbuquerqueMontenegroSobrinhoLtda';

function cliente(id: number, nome: string, extra: Record<string, unknown> = {}) {
  const em = new Date(Date.now() - 300_000).toISOString();
  return {
    id, nome, situacao: 'ativo', assinatura: 'ativa', numeros_total: 2, numeros_conectados: 1, numero_pior_status: 'desconectado', numero_pior_status_em: em, ultima_recebida_em: em,
    falhas_24h: 2, esperando_agora: 1, sem_resposta_agora: 1, custo_ia_mes_usd: 12.5, limite_custo_ia_usd: 20, custo_ia_percentual: 62, inicio_do_teste: null, dia_do_teste: null,
    minutos_de_suporte_mes: 25, calculado_em: em, atualizado_ha_s: 120, erro_em: null, atencao: ['numero_desconectado'], dados_completos: false, dados_faltando: ['cep', 'documento'], ...extra,
  };
}

async function abrir(page: Page, tema: TemaDoCliente, largura: number, altura: number): Promise<void> {
  await page.setViewportSize({ width: largura, height: altura });
  simularApi(page, { painel: 'equipe', tema });
  await page.route('**/api/equipe/suporte/clientes', (rota) =>
    rota.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify([cliente(1, 'Clínica Exemplo'), cliente(2, NOME_LONGO), cliente(3, NOME_SEM_QUEBRA, { conta_de_teste: true, assinatura: 'sem_assinatura', atencao: ['numero_desconectado', 'esperando_a_equipe', 'falhas_recentes'] })]),
    }),
  );
  await entrarComoSessao(page, tema);
  await page.goto('/admin/equipe/clientes');
  await page.waitForLoadState('networkidle');
}

for (const tema of ['deu-retorno', 'deu-retorno-escuro'] as TemaDoCliente[]) {
  test(`CAC390.1 e CAC390.2 390 px: nenhum cartão passa da tela, sem rolagem horizontal (${tema})`, async ({ page }) => {
    await abrir(page, tema, 390, 844);
    const cartoes = page.locator('[data-cartao]');
    await expect(cartoes).toHaveCount(3);
    await cartoes.nth(2).scrollIntoViewIfNeeded();
    await capturar(page, `clientes-390-${tema}`);
    const medidas = await cartoes.evaluateAll((els) => els.map((e) => { const r = e.getBoundingClientRect(); return { esquerda: r.left, direita: r.right }; }));
    for (const m of medidas) {
      expect(m.esquerda).toBeGreaterThanOrEqual(0);
      expect(m.direita).toBeLessThanOrEqual(390);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
    // O conteúdo de dentro do cartão também cabe nele (nada vazando para fora da borda)
    const vazando = await cartoes.evaluateAll((els) => els.filter((e) => e.scrollWidth > e.clientWidth).length);
    expect(vazando).toBe(0);
  });
}

test('CAC390.3 1920 px: continua a tabela de 12 colunas, sem os cartões', async ({ page }) => {
  await abrir(page, 'deu-retorno', 1920, 1000);
  await expect(page.locator('[data-tabela]')).toBeVisible();
  await expect(page.locator('[data-cartoes]')).toBeHidden();
  await expect(page.locator('[data-tabela] thead th')).toHaveCount(12);
  await expect(page.locator('[data-tabela] tbody tr')).toHaveCount(3);
  await capturar(page, 'clientes-1920');
});
