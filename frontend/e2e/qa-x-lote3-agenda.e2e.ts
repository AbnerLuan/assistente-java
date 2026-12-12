// QA do lote 3, CAX13.5 em navegador real: expediente segunda a sábado 06:00 a 17:00 na visão Semana; o domingo é "Fechado"; um compromisso às 18:00 estica a grade até 19:00;
// agenda sem expediente usa 07 a 20 e todos os dias aparecem "Fechado". (O e2e do implementador usa um seletor que não existe e uma API sem agenda; este substitui a prova.)
import { expect, test } from '@playwright/test';
import { entrarComoSessao, simularApi } from './api';
import { capturar } from './capturas';
import { SEG_A_SAB_06_17, simularAgenda } from './agenda-simulada';

async function abrirSemana(pagina: import('@playwright/test').Page, expediente: Record<string, string[][]>, compromisso = false): Promise<void> {
  await pagina.setViewportSize({ width: 1920, height: 889 });
  simularApi(pagina, { painel: 'cliente', tema: 'deu-retorno', mensagens: 45 });
  await simularAgenda(pagina, { expediente, compromissoDaTerca18: compromisso });
  await entrarComoSessao(pagina);
  await pagina.goto('/admin/cliente/agenda');
  await pagina.waitForLoadState('networkidle');
  await pagina.locator('[data-visao="semana"]').click();
  await pagina.waitForSelector('[data-grade]');
  await pagina.waitForLoadState('networkidle');
  await pagina.waitForTimeout(500);
}

async function horas(pagina: import('@playwright/test').Page): Promise<string[]> {
  return (await pagina.locator('.cal-horas__hora').allInnerTexts()).map((t) => t.trim());
}

test.describe('CAX13.5 (QA)', () => {
  test('segunda a sábado, 06 a 17: a grade vai de 06 a 16 e só o domingo é "Fechado"', async ({ page }) => {
    await abrirSemana(page, SEG_A_SAB_06_17);
    const h = await horas(page);
    expect(h[0]).toBe('06:00');
    expect(h[h.length - 1]).toBe('16:00');
    await expect(page.locator('[data-fechado]')).toHaveCount(1);
    await expect(page.locator('[data-fechado]')).toContainText('Fechado');
    await capturar(page, 'qa-agenda-semana-seg-a-sab');
  });

  test('compromisso às 18:00 de terça estica a grade até 19:00', async ({ page }) => {
    await abrirSemana(page, SEG_A_SAB_06_17, true);
    const h = await horas(page);
    expect(h[0]).toBe('06:00');
    expect(h[h.length - 1]).toBe('18:00');
    await capturar(page, 'qa-agenda-semana-compromisso-fora');
  });

  test('agenda sem expediente: 07 a 20 e os sete dias "Fechado"', async ({ page }) => {
    await abrirSemana(page, {});
    const h = await horas(page);
    expect(h[0]).toBe('07:00');
    expect(h[h.length - 1]).toBe('19:00');
    await expect(page.locator('[data-fechado]')).toHaveCount(7);
  });

  test('390 px: a grade da semana com dia fechado não estoura a largura da tela', async ({ page }) => {
    await abrirSemana(page, SEG_A_SAB_06_17);
    await page.setViewportSize({ width: 390, height: 844 });
    const larguraDoDocumento = await page.evaluate(() => document.documentElement.scrollWidth);
    expect(larguraDoDocumento).toBeLessThanOrEqual(391);
  });
});

// CAX12.2 em navegador real: o e2e do implementador não exercita o cartão "A IA esteve pausada neste período" (o exemplo sempre devolve ia_pausada_no_periodo: false).
test.describe('CAX12.2 (QA)', () => {
  async function abrirInicio(pagina: import('@playwright/test').Page, extra: Record<string, unknown>): Promise<void> {
    simularApi(pagina, { painel: 'cliente', tema: 'deu-retorno', mensagens: 45, estadoDaIa: 'pausada' });
    await pagina.route('**/api/cliente/inicio**', (rota) =>
      rota.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          periodo: { desde: '2026-10-09', ate: '2026-10-15' },
          atendidas: 20,
          fora_do_horario: 7,
          primeira_resposta_mediana_s: 60,
          esperando_agora: 0,
          sem_resposta_agora: 0,
          passadas_para_a_equipe: 0,
          passadas_em_conversas: 0,
          ia_pausada_no_periodo: false,
          anterior: { atendidas: 10, fora_do_horario: 2, primeira_resposta_mediana_s: 90, existe: true },
          retomadas: null,
          proximos_passos: null,
          ...extra,
        }),
      }),
    );
    await entrarComoSessao(pagina);
    await pagina.goto('/admin/cliente');
    await pagina.waitForLoadState('networkidle');
  }

  test('com a pausa provada o cartão mostra 0 e "A IA esteve pausada neste período"', async ({ page }) => {
    await abrirInicio(page, { ia_pausada_no_periodo: true });
    const cartao = page.locator('[data-cartao="passadas"]');
    await expect(cartao).toContainText('Passadas para a equipe');
    await expect(cartao).toContainText('0');
    await expect(cartao.locator('[data-ia-pausada]')).toHaveText('A IA esteve pausada neste período');
    expect(await page.locator('main').innerText()).not.toMatch(/\bDesligado\b|\bmodo\b/i);
    await capturar(page, 'qa-inicio-ia-pausada-no-periodo');
  });

  test('sem a prova o cartão mostra os números normais', async ({ page }) => {
    await abrirInicio(page, { ia_pausada_no_periodo: false, passadas_para_a_equipe: 5, passadas_em_conversas: 3 });
    const cartao = page.locator('[data-cartao="passadas"]');
    await expect(cartao).toContainText('5');
    await expect(cartao.locator('[data-ia-pausada]')).toHaveCount(0);
  });
});
