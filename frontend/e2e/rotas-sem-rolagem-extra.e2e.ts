// Spec vistoria X2: em nenhuma rota dos dois painéis uma área rola além do próprio conteúdo. As rotas vêm de src/app/app.routes.ts (e2e/rotas.ts); cada uma abre com a
// API simulada (e2e/api.ts) em 1920x889 e 390x844. Medida: para cada elemento com overflow auto/scroll, a altura de rolagem não passa da extensão real dos descendentes
// visíveis (sem os .otz-sr-only) mais o padding do elemento, com 2 px de tolerância. "Rolar" não é erro; rolar além do conteúdo é.
import { expect, test, type Page } from '@playwright/test';
import { appendFileSync } from 'node:fs';
import { entrarComoSessao, simularApi, type Cenario, type TemaDoCliente } from './api';
import { capturar } from './capturas';
import { rotasDosPaineis, type RotaDoPainel } from './rotas';

const TAMANHOS = [
  { nome: '1920x889', largura: 1920, altura: 889 },
  { nome: '390x844', largura: 390, altura: 844 },
];
const TOLERANCIA_PX = 2;
const rotas = rotasDosPaineis();

interface Excesso {
  elemento: string;
  rolagem: number;
  conteudo: number;
  sobra: number;
  motivo?: string;
}

// Roda no navegador. Devolve os elementos rolaveis cuja rolagem passa do conteúdo real.
function medirExcessos(tolerancia: number): Excesso[] {
  const descreve = (e: Element): string => {
    const classes = [...e.classList].slice(0, 3).map((c) => `.${c}`).join('');
    const pai = e.parentElement ? `${e.parentElement.tagName.toLowerCase()}${[...e.parentElement.classList].slice(0, 1).map((c) => `.${c}`).join('')} > ` : '';
    return `${pai}${e.tagName.toLowerCase()}${e.id ? `#${e.id}` : ''}${classes}`;
  };
  const candidatos: Element[] = [document.documentElement, ...document.querySelectorAll('body, body *')];
  const saida: Excesso[] = [];
  for (const el of candidatos) {
    const estilo = getComputedStyle(el);
    const rola = el === document.documentElement || el === document.body ? el === document.scrollingElement : /(auto|scroll)/.test(estilo.overflowY);
    // Campo de texto rola o próprio texto (não tem filhos para medir): fora
    if (!rola || estilo.display === 'none' || el instanceof HTMLTextAreaElement) continue;
    // DX2.1: a área rolável que contém .otz-sr-only (absoluto) é o bloco de referência dele (position diferente de static); senão o texto escondido vai parar na rolagem do ancestral
    if (el !== document.documentElement && el !== document.body && estilo.position === 'static' && el.querySelector('.otz-sr-only')) saida.push({ elemento: descreve(el), rolagem: 0, conteudo: 0, sobra: 0, motivo: 'contém .otz-sr-only e não tem position' });
    const alvo = el === document.scrollingElement ? document.scrollingElement! : el;
    if (alvo.clientHeight === 0 || alvo.scrollHeight <= alvo.clientHeight + tolerancia) continue;
    const caixa = alvo.getBoundingClientRect();
    const topo = el === document.scrollingElement ? -alvo.scrollTop : caixa.top - alvo.scrollTop + alvo.clientTop;
    let fim = 0;
    const percorrer = (no: Element): void => {
      for (const filho of no.children) {
        if (filho.classList.contains('otz-sr-only')) continue;
        const e = getComputedStyle(filho);
        if (e.display === 'none' || e.visibility === 'hidden' || e.position === 'fixed') continue;
        const r = filho.getBoundingClientRect();
        if (r.width > 0 || r.height > 0) fim = Math.max(fim, r.bottom - topo + parseFloat(e.marginBottom || '0'));
        percorrer(filho);
      }
    };
    percorrer(el === document.scrollingElement ? document.body : el);
    const rodape = el === document.scrollingElement ? 0 : parseFloat(estilo.paddingBottom || '0');
    const conteudo = Math.round(fim + rodape);
    if (alvo.scrollHeight > conteudo + tolerancia) saida.push({ elemento: descreve(el), rolagem: alvo.scrollHeight, conteudo, sobra: alvo.scrollHeight - conteudo });
  }
  return saida;
}

async function abrir(pagina: Page, rota: RotaDoPainel, tamanho: (typeof TAMANHOS)[number], tema: TemaDoCliente, extras: Partial<Cenario> = {}): Promise<string[]> {
  await pagina.setViewportSize({ width: tamanho.largura, height: tamanho.altura });
  const { semSimulacao } = simularApi(pagina, {
    painel: rota.painel,
    tema,
    perfil: rota.soPessoal ? 'PESSOAL' : 'ATENDIMENTO',
    verComo: rota.soVerComo || rota.url.startsWith('/equipe/clientes/1/'),
    mensagens: 45,
    numeroDeComandos: rota.url.endsWith('/comandos'),
    ...extras,
  });
  await entrarComoSessao(pagina, rota.painel === 'equipe' ? tema : undefined, rota.painel === 'cliente' && rota.soVerComo);
  await pagina.goto(`/admin${rota.url}`);
  await pagina.waitForLoadState('networkidle');
  // Os componentes carregam por partes (lazy) e o app termina de montar logo depois
  await pagina.waitForTimeout(500);
  // Para completar os dados de exemplo: SEM_SIMULACAO=arquivo lista os pedidos que a API simulada não conhece
  if (process.env['SEM_SIMULACAO'] && semSimulacao.size) appendFileSync(process.env['SEM_SIMULACAO'], `${rota.painel} ${rota.url}: ${[...semSimulacao].join(' | ')}
`);
  return [...semSimulacao];
}

test('as rotas dos dois painéis foram lidas de app.routes.ts', () => {
  const cliente = rotas.filter((r) => r.painel === 'cliente');
  const equipe = rotas.filter((r) => r.painel === 'equipe');
  expect(cliente.length, 'rotas do cliente').toBeGreaterThan(20);
  expect(equipe.length, 'rotas da equipe').toBeGreaterThan(30);
  expect(cliente.map((r) => r.modelo)).toContain('/cliente/conversas/:id');
  expect(equipe.map((r) => r.modelo)).toContain('/equipe/clientes/:id/agenda');
  expect(rotas.map((r) => r.modelo)).toContain('/numeros/:numeroId/quem-responde');
});

test.describe('CAX2.1: nenhuma área rola além do próprio conteúdo', () => {
  for (const rota of rotas) {
    for (const tamanho of TAMANHOS) {
      test(`${rota.painel} ${rota.modelo} ${tamanho.nome}`, async ({ page }) => {
        const semDados = await abrir(page, rota, tamanho, 'deu-retorno');
        // A tela abre no endereço pedido (sem redirecionar para o login nem para a página de erro) e todo pedido dela tem dado de exemplo
        // (uma rota que só leva à aba padrão, como /conversas/1/memoria, termina numa filha dela)
        const final = new URL(page.url()).pathname;
        expect(final === `/admin${rota.url}` || final.startsWith(`/admin${rota.url}/`), `endereço final ${final}`).toBe(true);
        expect(semDados, 'pedidos sem dado de exemplo (complete e2e/dados/exemplos.ts)').toEqual([]);
        const excessos = await page.evaluate(medirExcessos, TOLERANCIA_PX);
        if (excessos.length) await capturar(page, `rota-${rota.painel}${rota.modelo}-${tamanho.nome}-claro`);
        expect(excessos, `${rota.url}: ${excessos.map((e) => `${e.elemento} ${e.motivo ?? `rola ${e.rolagem} px para ${e.conteudo} px de conteúdo`}`).join('; ')}`).toEqual([]);
      });
    }
  }
});

test.describe('CAX2.2: o menu lateral do cliente não rola', () => {
  test('1920x889', async ({ page }) => {
    // O menu de quem não tem Agenda nem Envio em massa (11 itens), aberto pela equipe ("ver como"): a faixa de cima come 65 px e o menu fica com 760 px de altura
    await abrir(page, { painel: 'cliente', url: '/cliente', modelo: '/cliente', soPessoal: false, soVerComo: false }, TAMANHOS[0], 'deu-retorno', {
      menu: ['inicio', 'indicadores', 'conversas', 'esperando', 'configurar', 'whatsapp', 'relatorios', 'equipe', 'plano', 'ajuda', 'conta'],
      verComo: true,
    });
    await expect(page.locator('nav[data-menu="lateral"]')).toBeVisible();
    const medidas = await page.locator('nav[data-menu="lateral"]').evaluate((n) => ({ rolagem: n.scrollHeight, altura: n.clientHeight }));
    expect(medidas.rolagem, 'menu lateral: scrollHeight == clientHeight').toBe(medidas.altura);
  });
});
