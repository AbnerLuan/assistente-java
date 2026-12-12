// QA do lote 4 da vistoria (spec X, X14 a X16): conferências no navegador real (API simulada) e, com CAPTURAS=<pasta>, as capturas das telas mudadas em claro, escuro e 390 px.
//   CAPTURAS=C:/pasta/fora/do/repo npx playwright test roteiro-x-lote4
import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi, type TemaDoCliente } from './api';
import { exemplo } from './dados/exemplos';
import { capturar } from './capturas';

const TEMAS: { nome: string; id: TemaDoCliente }[] = [
  { nome: 'claro', id: 'deu-retorno' },
  { nome: 'escuro', id: 'deu-retorno-escuro' },
];
const TAMANHOS = [
  { nome: '1920x889', largura: 1920, altura: 889 },
  { nome: '390x844', largura: 390, altura: 844 },
];

const hoje = new Date();
const dia = (atras: number) => new Date(hoje.getTime() - atras * 86_400_000).toISOString().slice(0, 10);

// Uma conversa que escreve em vários dias: as barras somam mais que o cartão "Conversas atendidas" (CAX14.1)
function indicadores(url: URL, dias = 7) {
  const base = exemplo('/api/atendimento/indicadores', url.searchParams) as Record<string, any>;
  const por_dia = Array.from({ length: dias }, (_, i) => ({ dia: dia(dias - 1 - i), conversas: 6 + (i % 3), respondidas_ia: 4 + (i % 2), respondidas_colaborador: 1 + (i % 2) }));
  const total = 18;
  const tempos = (m: number) => ({ mediana_s: m, p90_s: m * 3, amostras: 31 });
  return {
    ...base,
    periodo: { desde: dia(dias - 1), ate: dia(0), dias },
    volume: { ...base['volume'], conversas_atendidas: total },
    ia: { ...base['ia'], taxa: 0.2 },
    tempos: { ...base['tempos'], primeira_resposta: tempos(300), espera_transferencia: tempos(311 * 3600 + 51 * 60) },
    por_dia,
    anterior: { ...base['anterior'], volume: { ...base['volume'], conversas_atendidas: 30 }, ia: { ...base['ia'], taxa: 0.4 }, tempos: { ...base['tempos'], primeira_resposta: tempos(224), espera_transferencia: tempos(600) } },
  };
}

async function preparar(page: Page, tema: TemaDoCliente, largura: number, altura: number, depois?: (page: Page) => void): Promise<void> {
  await page.setViewportSize({ width: largura, height: altura });
  simularApi(page, { painel: 'equipe', tema, mensagens: 45 });
  // As rotas registradas por último valem primeiro
  await page.route('**/api/status', (rota) =>
    rota.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ evolution: { estado: null }, conversas: { total: 3, autorizadas: 2, pendentes: 1 }, ultima_mensagem_em: new Date().toISOString(), perfil: 'ATENDIMENTO', outro_painel: false, numeros: { conectados: 1, ativos: 1, desativados: 1 }, recursos: { suporte: true } }) }),
  );
  await page.route('**/api/atendimento/indicadores?*', (rota) => rota.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(indicadores(new URL(rota.request().url()))) }));
  await page.route('**/api/equipe/planos', (rota) => {
    const planos = exemplo('/api/equipe/planos', new URLSearchParams()) as Record<string, any>[];
    const corpo = planos.map((p, i) => (i === 0 ? { ...p, anual_no_cartao: { parcelas: 12, parcela_centavos: 23700, total_centavos: 284400 } } : { ...p, anual_no_cartao: null }));
    return rota.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(corpo) });
  });
  await page.route('**/api/equipe/ia/ajustes-padrao', (rota) =>
    rota.request().method() !== 'GET'
      ? rota.fallback()
      : rota.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            publicada: { versao: 2, publicado_em: new Date().toISOString(), publicado_por: 'Marina', motivo: 'ajuste' },
            valores: { ia_modelo: 'claude-sonnet-5', limite_diario_usd: 2, agrupamento_s: 8 },
            campos: [
              { chave: 'ia_modelo', rotulo: 'Modelo de IA', explicacao: 'O modelo que responde.', tipo: 'modelo', minimo: null, maximo: null, padrao: 'claude-sonnet-5' },
              { chave: 'limite_diario_usd', rotulo: 'Limite diário de custo (US$)', explicacao: 'Quanto a IA pode gastar por dia em cada número.', tipo: 'decimal', minimo: 0, maximo: null, padrao: 1 },
              { chave: 'agrupamento_s', rotulo: 'Tempo para juntar mensagens (segundos)', explicacao: 'Espera o cliente terminar.', tipo: 'inteiro', minimo: 2, maximo: 120, padrao: 8 },
            ],
            modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }, { id: 'claude-opus-5', nome: 'Claude Opus 5' }, { id: 'claude-haiku-4-5', nome: 'Claude Haiku 4.5' }],
            historico: [],
            pode_publicar: true,
          }),
        }),
  );
  await page.route('**/api/logs?*', (rota) => {
    const base = (exemplo('/api/logs', new URLSearchParams()) as { itens: unknown[] }).itens;
    return rota.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ itens: base, proximo: 271 }) });
  });
  depois?.(page);
  await entrarComoSessao(page, tema);
}

async function abrir(page: Page, url: string): Promise<void> {
  await page.goto(`/admin${url}`);
  await page.waitForLoadState('networkidle');
  await page.waitForTimeout(500);
}

for (const tema of TEMAS) {
  for (const tamanho of TAMANHOS) {
    const sufixo = `${tema.nome}-${tamanho.nome}`;

    test(`visao-geral ${sufixo}`, async ({ page }) => {
      await preparar(page, tema.id, tamanho.largura, tamanho.altura);
      await abrir(page, '/atendimento/indicadores');
      // CAX14.1: o gráfico se chama "por dia" com mensagem, e o cartão segue contando cada conversa uma vez
      await expect(page.getByRole('heading', { name: 'Conversas com mensagem por dia' })).toBeVisible();
      await expect(page.locator('[data-nota-serie]')).toContainText('a soma dos dias passa do total');
      await expect(page.locator('[data-destaque="conversas"] .otz-kpi__valor')).toHaveText('18');
      // CAX14.4: o topo diz o desativado
      await expect(page.locator('[data-topo="numeros"]')).toHaveText(/1 conectado · 1 desativado/);
      await expect(page.locator('body')).not.toContainText('1 de 1 número');
      // CAX14.7: primeira resposta mais lenta em alerta; conversas atendidas sem cor; resolvidas pela IA menor em alerta
      await expect(page.locator('[data-destaque="primeira-resposta"] .otz-kpi__tendencia')).toHaveAttribute('data-qualidade', 'ruim');
      await expect(page.locator('[data-destaque="conversas"] .otz-kpi__tendencia')).not.toHaveAttribute('data-qualidade', /boa|ruim/);
      await expect(page.locator('[data-destaque="resolvidas"] .otz-kpi__tendencia')).toHaveAttribute('data-qualidade', 'ruim');
      await expect(page.locator('[data-destaque="espera"] .otz-kpi__valor')).toHaveText('12 dias');
      await expect(page.locator('body')).not.toContainText(/olaborador/);
      // CAX14.8: um rótulo por dia no eixo, sem rolagem horizontal da página
      await expect(page.locator('[data-eixo] li')).toHaveCount(7);
      const rolagem = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(rolagem).toBeLessThanOrEqual(1);
      // A série "Pela equipe" não usa a cor de erro; "Sem resposta" usa
      const cores = await page.evaluate(() => {
        const cor = (s: string) => {
          const e = document.querySelector(s);
          return e ? getComputedStyle(e).backgroundColor : null;
        };
        return { ia: cor('.serie__parte--1'), equipe: cor('.serie__parte--2'), sem: cor('.serie__parte--3') };
      });
      expect(cores.equipe).not.toBe(cores.sem);
      await capturar(page, `visao-geral-${sufixo}`);
      await page.locator('[data-destaques]').first().scrollIntoViewIfNeeded();
      await page.locator('app-serie-diaria').scrollIntoViewIfNeeded();
      await capturar(page, `visao-geral-grafico-${sufixo}`);
    });

    test(`topo-com-desativado ${sufixo}`, async ({ page }) => {
      await preparar(page, tema.id, tamanho.largura, tamanho.altura);
      await abrir(page, '/atendimento/indicadores');
      await page.evaluate(() => window.scrollTo(0, 0));
      await page.locator('header').first().screenshot({ path: process.env['CAPTURAS'] ? `${process.env['CAPTURAS']}/topo-com-desativado-${sufixo}.png` : undefined });
    });

    test(`numeros ${sufixo}`, async ({ page }) => {
      await preparar(page, tema.id, tamanho.largura, tamanho.altura);
      await abrir(page, '/numeros');
      await expect(page.getByText('Recebendo mensagens').first()).toBeVisible();
      await expect(page.locator('body')).not.toContainText('Ouvido');
      await capturar(page, `numeros-${sufixo}`);
    });

    test(`ajustes-padrao ${sufixo}`, async ({ page }) => {
      await preparar(page, tema.id, tamanho.largura, tamanho.altura);
      await abrir(page, '/equipe/ia');
      await page.locator('[data-aba="ajustes"]').click();
      await expect(page.locator('[data-aba-ajustes]')).toContainText('Limite diário de custo (R$)');
      await expect(page.locator('[data-aba-ajustes]')).not.toContainText('US$');
      await expect(page.locator('[data-aba-ajustes]')).not.toContainText(/0 a|—/);
      await expect(page.locator('[data-ajuste="ia_modelo"] option')).toHaveCount(3);
      await capturar(page, `ajustes-padrao-${sufixo}`);
    });

    test(`clientes-e-ficha-da-demonstracao ${sufixo}`, async ({ page }) => {
      await preparar(page, tema.id, tamanho.largura, tamanho.altura);
      let acessoAberto = false;
      await page.route('**/api/equipe/**/acesso*', (rota) => {
        acessoAberto = true;
        return rota.fallback();
      });
      await abrir(page, '/equipe/clientes');
      const estreito = tamanho.largura < 600;
      const demo = estreito ? page.locator('[data-cartoes] [data-cartao]').first() : page.locator('[data-tabela] [data-cliente][data-id="1"]');
      await expect(demo).toContainText('Deu Retorno (demonstração)');
      await expect(demo).not.toContainText('Sem assinatura');
      await expect(demo).not.toContainText('Dados incompletos');
      await expect(demo.locator('[data-abrir-demonstracao]')).toHaveText('Abrir demonstração');
      await expect(demo.locator('[data-ver-como]')).toHaveCount(0);
      await expect((estreito ? page.locator('[data-cartoes] [data-cartao] [data-ver-como]') : page.locator('[data-tabela] [data-cliente][data-id="2"] [data-ver-como]')).first()).toBeVisible();
      await demo.scrollIntoViewIfNeeded();
      await capturar(page, `clientes-${sufixo}`);
      // CAX16.3: o link leva à Visão geral da própria equipe, sem chamar a rota de acesso
      await demo.locator('[data-abrir-demonstracao]').click();
      await page.waitForLoadState('networkidle');
      expect(acessoAberto).toBe(false);
      expect(await page.evaluate(() => sessionStorage.getItem('assistente.acesso'))).toBeNull();
      await abrir(page, '/equipe/clientes/1');
      await expect(page.locator('[data-titulo]')).toHaveText('Deu Retorno (demonstração)');
      await expect(page.locator('[data-sem-assinatura]')).toHaveCount(0);
      await page.locator('[data-titulo]').scrollIntoViewIfNeeded();
      await capturar(page, `ficha-demonstracao-${sufixo}`);
    });

    test(`planos-e-precos ${sufixo}`, async ({ page }) => {
      await preparar(page, tema.id, tamanho.largura, tamanho.altura);
      await abrir(page, '/equipe/planos');
      await expect(page.locator('[data-plano="essencial"] [data-anual-resumo]')).toHaveText('Anual: à vista R$ 1.990,00 · 12x de R$ 237,00 no cartão (R$ 2.844,00)');
      await expect(page.locator('[data-plano="essencial"] [data-adicional]')).not.toHaveAttribute('placeholder', /\S/);
      await expect(page.locator('[data-plano="essencial"] [data-exemplo]').first()).toHaveText('Exemplo: 97,00');
      await capturar(page, `planos-${sufixo}`);
    });

    test(`logs ${sufixo}`, async ({ page }) => {
      await preparar(page, tema.id, tamanho.largura, tamanho.altura);
      await abrir(page, '/logs');
      const linha = page.locator('tr[data-id]').first();
      await linha.locator('td').first().click();
      await expect(page.locator('[data-detalhe]').first()).toBeVisible();
      await expect(page.locator('[data-rodape]')).toContainText('Mostrando 30 registros.');
      await expect(page.locator('[data-acao="mais"]')).toBeVisible();
      await capturar(page, `logs-${sufixo}`);
    });
  }
}
