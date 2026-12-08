// Spec X, lote 2 (X5 a X9): o primeiro acesso do cliente em navegador real, API simulada (e2e/api.ts). CAXL2.1, CAXL2.3, CAXL2.5, CAXL2.6, CAXL2.7 e CAXL2.8.
import { expect, test } from '@playwright/test';
import { entrarComoSessao, simularApi, type Cenario } from './api';

async function abrir(pagina: import('@playwright/test').Page, url: string, extras: Partial<Cenario> = {}, comSessao = true): Promise<void> {
  simularApi(pagina, { painel: 'cliente', tema: 'deu-retorno', mensagens: 45, ...extras });
  if (comSessao) await entrarComoSessao(pagina);
  await pagina.goto(`/admin${url}`);
  await pagina.waitForLoadState('networkidle');
}

test.describe('CAXL2.1 e CAXL2.3: o Início durante a ativação', () => {
  test('sem WhatsApp: as seis etapas, um botão e nenhum link para tela bloqueada', async ({ page }) => {
    await abrir(page, '/cliente', { ativacao: 'sem-whatsapp' });
    await expect(page.locator('[data-saudacao-da-ativacao]')).toHaveText('Estamos configurando o seu atendimento');
    await expect(page.locator('[data-ativacao] [data-etapa]')).toHaveCount(6);
    await expect(page.locator('[data-etapa="cadastro_aprovado"]')).toHaveAttribute('data-estado', 'feito');
    await expect(page.locator('[data-etapa="whatsapp_conectado"]')).toHaveAttribute('data-estado', 'falta');
    await expect(page.locator('[data-falar-com-a-gente]')).toHaveCount(1);
    for (const bloqueada of ['/cliente/configurar', '/cliente/conversas', '/cliente/indicadores', '/cliente/whatsapp']) {
      // o menu lateral é navegação; o conteúdo do Início não tem link para elas
      await expect(page.locator(`main a[href$="${bloqueada}"]`)).toHaveCount(0);
    }
  });

  test('com serviços conferidos e a conversa marcada, o cliente vê as duas', async ({ page }) => {
    await abrir(page, '/cliente', { ativacao: 'andamento' });
    await expect(page.locator('[data-etapa="servicos_conferidos"]')).toHaveAttribute('data-estado', 'feito');
    await expect(page.locator('[data-apoio="conversa_de_ativacao"]')).toHaveText(/^Marcada para \d{2}\/\d{2} às 14:30$/);
  });

  test('número conectado em modo acompanhado: WhatsApp feito e a primeira semana em andamento', async ({ page }) => {
    await abrir(page, '/cliente', { ativacao: 'acompanhada' });
    await expect(page.locator('[data-etapa="whatsapp_conectado"]')).toHaveAttribute('data-estado', 'feito');
    await expect(page.locator('[data-etapa="primeira_semana_acompanhada"]')).toHaveAttribute('data-estado', 'andamento');
  });

  test('com a IA respondendo (sem a lista) o Início é o de sempre', async ({ page }) => {
    await abrir(page, '/cliente');
    await expect(page.locator('[data-ativacao]')).toHaveCount(0);
  });
});

test.describe('CAXL2.5: o estado vazio único antes de conectar', () => {
  for (const [nome, url] of [['Configurar a IA', '/cliente/configurar'], ['Conversas', '/cliente/conversas'], ['Indicadores', '/cliente/indicadores']] as const) {
    test(nome, async ({ page }) => {
      await abrir(page, url, { ativacao: 'sem-whatsapp' });
      await expect(page.locator('[data-antes-de-conectar]')).toHaveText('Aparece aqui depois que o seu WhatsApp for conectado na conversa de ativação');
      await expect(page.getByRole('link', { name: 'Conectar WhatsApp' })).toHaveCount(0);
      await expect(page.locator('[data-cartao]')).toHaveCount(0);
    });
  }

  test('Meu WhatsApp mantém o passo a passo e diz que é na conversa de ativação', async ({ page }) => {
    await abrir(page, '/cliente/whatsapp', { ativacao: 'sem-whatsapp' });
    await expect(page.locator('[data-na-conversa-de-ativacao]')).toHaveText('A gente faz isso junto com você na conversa de ativação');
    await expect(page.locator('[data-passos-de-conexao]')).toBeVisible();
  });
});

test.describe('CAXL2.6: Plano em teste', () => {
  test('sem cobrança ativa: o dia, o plano, o valor e a frase, sem data de cobrança', async ({ page }) => {
    await abrir(page, '/cliente/plano', { cobranca: 'teste-sem-asaas' });
    await expect(page.locator('[data-teste-ate]')).toHaveText(/^\s*Dia \d+ de 30 · termina em \d{2}\/\d{2}\s*$/);
    await expect(page.locator('[data-teste-plano]')).toContainText('Plano Essencial');
    await expect(page.locator('[data-cobranca-nao-ativada]')).toHaveText('A cobrança ainda não foi ativada. A gente fala com você antes do fim do teste.');
    await expect(page.locator('[data-primeira-cobranca]')).toHaveCount(0);
  });

  test('com a cobrança ativa: a data da primeira cobrança aparece', async ({ page }) => {
    await abrir(page, '/cliente/plano', { cobranca: 'teste-com-asaas' });
    await expect(page.locator('[data-primeira-cobranca]')).toBeVisible();
    await expect(page.locator('[data-cobranca-nao-ativada]')).toHaveCount(0);
  });

  test('no "Ver como" a equipe vê o plano e o valor do responsável', async ({ page }) => {
    await abrir(page, '/cliente/plano', { cobranca: 'teste-sem-asaas', verComo: true, responsavel: false });
    await expect(page.locator('[data-plano]')).toHaveText('Essencial');
  });
});

test.describe('CAXL2.7: Minha conta', () => {
  test('nenhuma tela do cliente, fora do "Ver como", fala em "ficha do cliente"', async ({ page }) => {
    await abrir(page, '/cliente/conta');
    await expect(page.locator('main')).not.toContainText('ficha do cliente');
    await abrir(page, '/cliente/conta', { responsavel: false });
    await expect(page.locator('main')).not.toContainText('ficha do cliente');
  });

  test('no "Ver como" é uma frase por quadro; quem não é o responsável lê o motivo', async ({ page }) => {
    await abrir(page, '/cliente/conta', { verComo: true, responsavel: false });
    const frases = page.locator('[data-sem-edicao]');
    await expect(frases.first()).toHaveText('Para editar pela equipe, use os dados cadastrais na ficha');
    await expect(page.locator('[data-faltam-equipe]')).toHaveCount(0);
  });
});

test.describe('CAXL2.8: cadastro', () => {
  test('o texto do último passo', async ({ page }) => {
    await abrir(page, '/cadastro', {}, false);
    await expect(page.locator('body')).toContainText('A gente configura e conecta o WhatsApp junto com você.');
  });

  test('com sessão, /cadastro leva ao próprio painel', async ({ page }) => {
    await abrir(page, '/cadastro');
    await expect(page).not.toHaveURL(/\/cadastro/);
  });
});
