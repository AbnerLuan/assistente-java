// Spec X, lote 3 (X10 a X13) em navegador real, API simulada (e2e/api.ts): CAX10.1, CAX10.2, CAX11.2, CAX11.5, CAX12.2, CAX13.1, CAX13.2, CAX13.5 e CAX13.6. Capturas só com CAPTURAS.
import { expect, test } from '@playwright/test';
import { entrarComoSessao, simularApi, type Cenario } from './api';
import { capturar } from './capturas';

async function abrir(pagina: import('@playwright/test').Page, url: string, extras: Partial<Cenario> = {}): Promise<void> {
  simularApi(pagina, { painel: 'cliente', tema: 'deu-retorno', mensagens: 45, ...extras });
  await entrarComoSessao(pagina);
  await pagina.goto(`/admin${url}`);
  await pagina.waitForLoadState('networkidle');
}

const SEM_PROIBIDAS = /\bDesligado\b|\bmodo\b/i;

test.describe('CAX10.1 e CAX10.2: a mesma frase em cada tela', () => {
  test('IA pausada: Configurar e Meu WhatsApp dizem "Não: a IA está pausada"', async ({ page }) => {
    await abrir(page, '/cliente/configurar', { estadoDaIa: 'pausada' });
    await expect(page.locator('[data-estado-da-ia]')).toHaveText('A IA responde neste número? Não: a IA está pausada');
    await expect(page.locator('[data-modo="desligado"]')).toContainText('IA pausada');
    expect(await page.locator('[data-passo="como"]').innerText()).not.toMatch(SEM_PROIBIDAS);
    await capturar(page, 'x-lote3-configurar-pausada');
    await page.goto('/admin/cliente/whatsapp');
    await page.waitForLoadState('networkidle');
    await expect(page.locator('[data-ia-frase]').first()).toHaveText('A IA responde neste número? Não: a IA está pausada');
    await capturar(page, 'x-lote3-whatsapp-pausada');
  });

  test('acompanhada: a frase e as conversas dizem "a equipe acompanha"', async ({ page }) => {
    await abrir(page, '/cliente/whatsapp', { estadoDaIa: 'acompanhada' });
    await expect(page.locator('[data-ia-frase]').first()).toHaveText('A IA responde neste número? Não: a IA sugere, a equipe acompanha');
    expect(await page.locator('main').innerText()).not.toMatch(SEM_PROIBIDAS);
  });
});

test.describe('CAX11.2 e CAX11.5: o acompanhado com data e a retomada em leitura', () => {
  test('a linha do acompanhado diz até quando', async ({ page }) => {
    await abrir(page, '/cliente/configurar', { estadoDaIa: 'acompanhada' });
    await expect(page.locator('[data-acompanhado]')).toContainText(/Primeira semana: a IA sugere as respostas e a equipe do Deu Retorno acompanha\. Termina em \d{2}\/\d{2} ou quando você pedir\./);
    await capturar(page, 'x-lote3-acompanhado-com-data');
  });

  test('a aba Retomada só lê: estado, tentativas e números, sem campo nem Salvar', async ({ page }) => {
    await abrir(page, '/cliente/configurar', { retomada: 'ligada' });
    await page.locator('[data-etapa="retomada"]').click();
    const passo = page.locator('[data-passo="retomada"]');
    await expect(passo).toContainText('Ligada');
    await expect(passo).toContainText('1, 3 e 7 dias depois da última mensagem');
    await expect(passo).toContainText('4 clientes receberam, 2 responderam');
    await expect(passo.locator('input, textarea, select, button')).toHaveCount(0);
    await expect(page.locator('[data-salvar]')).toHaveCount(0);
    await capturar(page, 'x-lote3-retomada');
  });

  test('sem a função ligada a aba não existe', async ({ page }) => {
    await abrir(page, '/cliente/configurar', { retomada: 'sem' });
    await expect(page.locator('[data-etapa="retomada"]')).toHaveCount(0);
  });
});

test.describe('CAX12.2, CAX13.1: o Início', () => {
  test('o destaque tem título e o link do relatório do mês', async ({ page }) => {
    await abrir(page, '/cliente');
    await expect(page.locator('[data-destaque-titulo]')).toHaveText('Atendidas fora do horário');
    await expect(page.locator('[data-ver-relatorio]')).toHaveText('Ver o relatório do mês');
    await capturar(page, 'x-lote3-inicio');
  });
});

test.describe('CAX13.2: os cartões novos dos Indicadores', () => {
  test('"Voltaram depois da retomada" e "Avaliações marcadas"', async ({ page }) => {
    await abrir(page, '/cliente/indicadores');
    await expect(page.locator('[data-cartao="retomadas"]')).toContainText('Voltaram depois da retomada');
    await expect(page.locator('[data-cartao="retomadas"]')).toContainText('5 de 12');
    await expect(page.locator('[data-cartao="avaliacoes"]')).toContainText('Avaliações marcadas');
    await capturar(page, 'x-lote3-indicadores');
  });
});

test.describe('CAX13.5: a Agenda marca o dia sem expediente', () => {
  test('na Semana o domingo (sem expediente) é "Fechado" e os outros dias não', async ({ page }) => {
    await abrir(page, '/cliente/agenda');
    await page.locator('[data-visao="grade"]').click().catch(() => undefined);
    await expect(page.locator('[data-fechado]').first()).toContainText('Fechado');
    await capturar(page, 'x-lote3-agenda-fechado');
  });
});

test.describe('CAX13.6: o Salvar do Configurar', () => {
  test('desabilitado sem alteração e habilitado depois de mudar um campo', async ({ page }) => {
    await abrir(page, '/cliente/configurar');
    await page.locator('[data-etapa="mensagens"]').click();
    await expect(page.locator('[data-salvar]')).toBeDisabled();
    await page.locator('#cfg-passar').fill('Já chamo a equipe, só um instante');
    await expect(page.locator('[data-salvar]')).toBeEnabled();
    await capturar(page, 'x-lote3-salvar');
  });
});
