// Spec 39 na conversa do Atendimento: CA39.5 (histórico e envio na coluna principal, três abas na lateral, botão
// "Detalhes"), CA39.6 ("Por que respondeu assim" pelo pedido_id; HTTP e códigos só em "Detalhes técnicos",
// recolhido), D6 ("Responder" abre com ?foco=envio e foca o campo uma vez) e CA39.10 (contagem de caracteres do
// envio). jsdom não tem layout: a largura é conferida pelas regras do .css lido do disco. API simulada; dados
// sintéticos.
import { ComponentFixture } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { MensagemAtendimento, PedidoReal } from '../core/api';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import {
  BASE,
  bombear,
  comoUsuario,
  detalheConversa,
  el,
  lerArquivo,
  limparBed,
  mensagem,
  prepararBed,
  texto,
} from '../test/spec39';

const ROTAS: Routes = [{ path: 'atendimento/:id', component: AtendimentoConversaPage }];

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({ rotas: ROTAS });
});
afterEach(() => limparBed());

function pedido(id: number, extra: Partial<PedidoReal> = {}): PedidoReal {
  return {
    id,
    iniciado_em: '2026-10-16T09:10:00',
    concluido_em: '2026-10-16T09:10:05',
    acao: 'responder',
    mensagens: ['Olá!'],
    motivo: null,
    mensagem_cliente: 'oi',
    erro: null,
    http_status: 200,
    duracao_ms: 900,
    enviadas: 1,
    descartada_motivo: null,
    ...extra,
  };
}

const pedidoDetalhe = (): TestRequest => http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/10`);

async function abrir(
  d = detalheConversa(),
  url = '/atendimento/10',
): Promise<ComponentFixture<AtendimentoConversaPage>> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  pedidoDetalhe().flush(d);
  await bombear(h.fixture as ComponentFixture<unknown>);
  return h.fixture as unknown as ComponentFixture<AtendimentoConversaPage>;
}

const abas = (f: ComponentFixture<unknown>) => Array.from(el(f).querySelectorAll<HTMLElement>('[role="tab"]'));
const aba = (f: ComponentFixture<unknown>, id: string) => el(f).querySelector<HTMLElement>(`[data-aba="${id}"]`)!;
const painel = (f: ComponentFixture<unknown>, id: string) => el(f).querySelector<HTMLElement>(`#atendimento-painel-${id}`)!;
const detalhes = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('[data-detalhes]')!;
const campo = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLTextAreaElement>('#atendimento-envio-texto')!;

function digitar(f: ComponentFixture<unknown>, valor: string): void {
  const c = campo(f);
  c.value = valor;
  c.dispatchEvent(new Event('input'));
}

describe('CA39.5 conversa: colunas e abas', () => {
  it('CA39.5 histórico e campo de envio ficam na coluna principal; as três abas, na lateral', async () => {
    const f = await abrir(detalheConversa({ mensagens: [mensagem(1)] }));
    const principal = el(f).querySelector('.atendimento-conversa__principal')!;
    const lateral = el(f).querySelector('#atendimento-conversa-lateral')!;
    expect(principal.querySelector('ol[aria-label="Mensagens"]')).not.toBeNull();
    expect(principal.querySelector('#atendimento-envio-texto')).not.toBeNull();
    expect(lateral.contains(principal)).toBe(false);
    expect(lateral.querySelector('#atendimento-envio-texto')).toBeNull();
    expect(lateral.querySelector('ol[aria-label="Mensagens"]')).toBeNull();
    expect(abas(f).map(texto)).toEqual(['Situação', 'Transferências e eventos', 'Respostas da IA']);
    for (const a of abas(f)) expect(lateral.contains(a)).toBe(true);
  });

  it('CA39.5 abas: tablist/tab/tabpanel ligados por id, só a ativa selecionada e com tabindex 0', async () => {
    const f = await abrir();
    expect(el(f).querySelector('[role="tablist"]')).not.toBeNull();
    expect(abas(f).map((a) => a.getAttribute('aria-selected'))).toEqual(['true', 'false', 'false']);
    expect(abas(f).map((a) => a.getAttribute('tabindex'))).toEqual(['0', '-1', '-1']);
    for (const a of abas(f)) {
      const p = el(f).querySelector<HTMLElement>('#' + a.getAttribute('aria-controls'))!;
      expect(p.getAttribute('role')).toBe('tabpanel');
      expect(p.getAttribute('aria-labelledby')).toBe(a.id);
    }
    expect(painel(f, 'situacao').hidden).toBe(false);
    expect(painel(f, 'eventos').hidden).toBe(true);
    expect(painel(f, 'ia').hidden).toBe(true);
  });

  it('CA39.5 clicar em cada aba mostra só o painel dela', async () => {
    const f = await abrir();
    for (const id of ['eventos', 'ia', 'situacao']) {
      aba(f, id).click();
      await bombear(f);
      for (const outro of ['situacao', 'eventos', 'ia']) expect(painel(f, outro).hidden, `${id}/${outro}`).toBe(outro !== id);
      expect(aba(f, id).getAttribute('aria-selected')).toBe('true');
    }
  });

  it('CA39.5 setas navegam entre as abas com volta ao início/fim e movem o foco; outras teclas não fazem nada', async () => {
    const f = await abrir();
    const tecla = (alvo: HTMLElement, key: string) => {
      const e = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
      alvo.dispatchEvent(e);
      return e;
    };
    const e1 = tecla(aba(f, 'situacao'), 'ArrowLeft'); // volta ao fim
    await bombear(f);
    expect(e1.defaultPrevented).toBe(true);
    expect(aba(f, 'ia').getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(aba(f, 'ia'));
    tecla(aba(f, 'ia'), 'ArrowRight'); // volta ao início
    await bombear(f);
    expect(aba(f, 'situacao').getAttribute('aria-selected')).toBe('true');
    const e2 = tecla(aba(f, 'situacao'), 'a');
    await bombear(f);
    expect(e2.defaultPrevented).toBe(false);
    expect(aba(f, 'situacao').getAttribute('aria-selected')).toBe('true');
  });

  it('CA39.5 aba Situação tem o estado e as ações; aba Eventos tem as transferências; aba IA tem as respostas', async () => {
    const f = await abrir(
      detalheConversa({
        estado: 'humano',
        pedidos: [pedido(7)],
        eventos: [
          { id: 1, tipo: 'estado_alterado', de: 'ia', para: 'humano', origem: 'ia', criado_em: '2026-10-16T09:00:00', dados: { motivo: 'cliente irritado' } },
        ],
      }),
    );
    expect(painel(f, 'situacao').querySelector('app-selo-estado')).not.toBeNull();
    expect(texto(painel(f, 'situacao'))).toContain('Devolver à IA');
    expect(painel(f, 'eventos').querySelector('table[aria-label="Eventos"]')).not.toBeNull();
    expect(texto(painel(f, 'eventos'))).toContain('cliente irritado');
    expect(painel(f, 'ia').querySelector('table[aria-label="Respostas da IA"]')).not.toBeNull();
  });

  it('CA39.5 "Detalhes" abre e fecha a lateral (aria-expanded, aria-controls para o id real)', async () => {
    const f = await abrir();
    const lateral = el(f).querySelector<HTMLElement>('#atendimento-conversa-lateral')!;
    expect(detalhes(f).getAttribute('aria-controls')).toBe(lateral.id);
    expect(detalhes(f).getAttribute('aria-expanded')).toBe('false');
    expect(lateral.classList.contains('atendimento-conversa__lateral--aberta')).toBe(false);
    detalhes(f).click();
    await bombear(f);
    expect(detalhes(f).getAttribute('aria-expanded')).toBe('true');
    expect(lateral.classList.contains('atendimento-conversa__lateral--aberta')).toBe(true);
    detalhes(f).click();
    await bombear(f);
    expect(lateral.classList.contains('atendimento-conversa__lateral--aberta')).toBe(false);
  });

  it('CA39.5 o CSS: lateral escondida por padrão, aberta pela classe; duas colunas e sem o botão por container de 52 rem', async () => {
    const css = await lerArquivo('src/app/atendimento/atendimento-conversa-abas.css');
    expect(css).toMatch(/\.atendimento-conversa__lateral\s*\{\s*display:\s*none/);
    expect(css).toMatch(/\.atendimento-conversa__lateral--aberta\s*\{\s*display:\s*block/);
    const q = css.match(/@container\s*\(min-width:\s*52rem\)\s*\{([\s\S]*)\}\s*$/);
    expect(q, '@container (min-width: 52rem)').not.toBeNull();
    expect(q![1]).toMatch(/\.atendimento-conversa__lateral\s*\{\s*display:\s*block/);
    expect(q![1]).toMatch(/\.atendimento-conversa__detalhes\s*\{\s*display:\s*none/);
    expect(q![1]).toMatch(/grid-template-columns:\s*minmax\(0,\s*1fr\)\s*minmax\(20rem,\s*26rem\)/);
    // Spec U3 (CAU3.5): o envio era sticky e passava por cima do histórico; agora é a coluna flex com o histórico rolando e o formulário fixo embaixo (specu3-conversa-css.spec.ts)
    expect(q![1]).not.toMatch(/position:\s*sticky/);
  });

  it('CA39.5 trocar de conversa volta à aba Situação e fecha "Detalhes"', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento/10');
    pedidoDetalhe().flush(detalheConversa());
    const f = h.fixture as ComponentFixture<unknown>;
    await bombear(f);
    aba(f, 'ia').click();
    detalhes(f).click();
    await bombear(f);
    await h.navigateByUrl('/atendimento/11');
    http.expectOne(`${BASE}/conversas/11`).flush(detalheConversa({ conversa_id: 11 }));
    await bombear(f);
    expect(aba(f, 'situacao').getAttribute('aria-selected')).toBe('true');
    expect(detalhes(f).getAttribute('aria-expanded')).toBe('false');
  });

  it('CA39.5 conversa sem mensagens, sem eventos e sem pedidos: estados vazios nos três painéis, sem quebrar', async () => {
    const f = await abrir(detalheConversa({ mensagens: [], eventos: [], pedidos: undefined }));
    expect(texto(el(f))).toContain('Nenhuma mensagem ainda');
    expect(texto(painel(f, 'eventos'))).toContain('Nenhuma mudança de estado ainda.');
    expect(texto(painel(f, 'ia'))).toContain('A IA ainda não respondeu nesta conversa.');
  });

  it('CA39.5 sem permissão de editar a conversa nem enviar: sem ações e sem campo de envio, abas intactas', async () => {
    comoUsuario({ atendimento_conversas: 'ver' });
    const f = await abrir();
    expect(campo(f)).toBeNull();
    expect(abas(f)).toHaveLength(3);
  });
});

describe('CA39.6 "Por que respondeu assim" e Detalhes técnicos', () => {
  const comVinculo = (extra: Partial<MensagemAtendimento> = {}) =>
    detalheConversa({
      mensagens: [
        mensagem(1, { papel: 'user', texto: 'oi' }),
        mensagem(2, { papel: 'assistant', texto: 'Olá!', pedido_id: 7, ...extra }),
        mensagem(3, { papel: 'assistant', texto: 'Mais uma', pedido_id: 8 }),
      ],
      pedidos: [pedido(8), pedido(7)],
    });
  const link = (f: ComponentFixture<unknown>) => Array.from(el(f).querySelectorAll<HTMLButtonElement>('[data-por-que]'));

  it('CA39.6 a mensagem da IA com pedido_id ganha o link; abre Respostas da IA na linha do mesmo pedido', async () => {
    const f = await abrir(comVinculo());
    expect(link(f)).toHaveLength(2);
    expect(texto(link(f)[0])).toBe('Por que respondeu assim');
    link(f)[0].click(); // mensagem 2 -> pedido 7
    await bombear(f);
    expect(aba(f, 'ia').getAttribute('aria-selected')).toBe('true');
    expect(painel(f, 'ia').hidden).toBe(false);
    expect(detalhes(f).getAttribute('aria-expanded')).toBe('true');
    const marcadas = Array.from(el(f).querySelectorAll('tr.atendimento-conversa__destaque'));
    expect(marcadas).toHaveLength(1);
    expect(marcadas[0].getAttribute('data-pedido')).toBe('7');
    link(f)[1].click(); // mensagem 3 -> pedido 8: a marca migra, não se acumula
    await bombear(f);
    const depois = Array.from(el(f).querySelectorAll('tr.atendimento-conversa__destaque'));
    expect(depois.map((r) => r.getAttribute('data-pedido'))).toEqual(['8']);
  });

  it('CA41.11 mensagem antiga (pedido_id nulo) sem link e a nova da IA com pedido_id mostra o link e abre a resposta certa', async () => {
    const f = await abrir(
      detalheConversa({
        mensagens: [
          mensagem(1, { papel: 'assistant', texto: 'antiga', pedido_id: null }),
          mensagem(2, { papel: 'assistant', texto: 'nova', pedido_id: 8 }),
        ],
        pedidos: [pedido(8), pedido(7)],
      }),
    );
    expect(link(f)).toHaveLength(1);
    expect(texto(link(f)[0])).toBe('Por que respondeu assim');
    link(f)[0].click();
    await bombear(f);
    expect(aba(f, 'ia').getAttribute('aria-selected')).toBe('true');
    const marcadas = Array.from(el(f).querySelectorAll('tr.atendimento-conversa__destaque'));
    expect(marcadas.map((r) => r.getAttribute('data-pedido'))).toEqual(['8']);
  });

  it('CA39.6 sem pedido_id (o servidor de hoje): nenhum link, mesmo com pedidos na lista', async () => {
    const f = await abrir(
      detalheConversa({
        mensagens: [mensagem(2, { papel: 'assistant' }), mensagem(3, { papel: 'assistant', pedido_id: null })],
        pedidos: [pedido(7)],
      }),
    );
    expect(link(f)).toHaveLength(0);
  });

  it('CA39.6 a mensagem do cliente ou do colaborador com pedido_id não ganha o link (é "mensagem enviada pela IA")', async () => {
    const f = await abrir(
      detalheConversa({
        mensagens: [mensagem(1, { papel: 'user', pedido_id: 7 }), mensagem(2, { papel: 'atendente', pedido_id: 7 })],
        pedidos: [pedido(7)],
      }),
    );
    expect(link(f)).toHaveLength(0);
  });

  it('CA39.6 pedido_id que não está na lista de pedidos: abre a aba, nada marcado, sem quebrar', async () => {
    const f = await abrir(comVinculo({ pedido_id: 999 }));
    link(f)[0].click();
    await bombear(f);
    expect(aba(f, 'ia').getAttribute('aria-selected')).toBe('true');
    expect(el(f).querySelectorAll('tr.atendimento-conversa__destaque')).toHaveLength(0);
  });

  it('CA39.6 o HTTP e o código de descarte só aparecem dentro de "Detalhes técnicos", que vem recolhido', async () => {
    const f = await abrir(
      detalheConversa({
        pedidos: [
          pedido(1, { http_status: 503, erro: 'http_5xx', acao: null, mensagens: [], enviadas: 0 }),
          pedido(2, { http_status: 200, descartada_motivo: 'humano_assumiu', enviadas: 0 }),
          pedido(3, { http_status: null, descartada_motivo: null }),
        ],
      }),
    );
    const tabela = painel(f, 'ia').querySelector('table')!;
    const t1 = tabela.querySelector<HTMLElement>('[data-pedido="1"]')!;
    const t2 = tabela.querySelector<HTMLElement>('[data-pedido="2"]')!;
    const t3 = tabela.querySelector<HTMLElement>('[data-pedido="3"]')!;
    for (const tr of [t1, t2]) {
      const d = tr.querySelector<HTMLDetailsElement>('details[data-detalhes-tecnicos]')!;
      expect(d, tr.getAttribute('data-pedido') ?? '').not.toBeNull();
      expect(d.open).toBe(false);
      expect(texto(d.querySelector('summary'))).toBe('Detalhes técnicos');
    }
    expect(texto(t1.querySelector('details'))).toContain('HTTP 503');
    expect(texto(t2.querySelector('details'))).toContain('HTTP 200');
    expect(texto(t2.querySelector('details'))).toContain('Código: humano_assumiu');
    // fora do <details>: nenhum "HTTP nnn" nem o código cru
    for (const tr of [t1, t2]) {
      const clone = tr.cloneNode(true) as HTMLElement;
      clone.querySelector('details')?.remove();
      expect(texto(clone), tr.getAttribute('data-pedido')!).not.toMatch(/HTTP \d{3}\b/);
      expect(texto(clone)).not.toContain('humano_assumiu');
    }
    // sem http nem descarte: nada de detalhes técnicos vazios
    expect(t3.querySelector('details')).toBeNull();
  });
});

describe('D6 "Responder": ?foco=envio foca o campo de envio uma vez', () => {
  it('D6 com ?foco=envio o campo de envio recebe o foco depois de carregar', async () => {
    const f = await abrir(detalheConversa({ estado: 'humano', aguardando_humano_desde: '2026-10-16T14:00:00' }), '/atendimento/10?foco=envio');
    expect(document.activeElement).toBe(campo(f));
  });

  it('D6 sem o parâmetro ninguém é focado', async () => {
    const f = await abrir();
    expect(document.activeElement).not.toBe(campo(f));
  });

  it('D6 com outro valor em ?foco= ninguém é focado', async () => {
    const f = await abrir(undefined, '/atendimento/10?foco=outro');
    expect(document.activeElement).not.toBe(campo(f));
  });

  it('D6 o foco acontece uma vez: depois de o usuário sair do campo, o polling não o traz de volta', async () => {
    const f = await abrir(detalheConversa({ estado: 'humano' }), '/atendimento/10?foco=envio');
    expect(document.activeElement).toBe(campo(f));
    campo(f).blur();
    el(f).querySelector<HTMLElement>('[data-detalhes]')!.focus();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedidoDetalhe().flush(detalheConversa({ estado: 'humano' }));
    await bombear(f);
    expect(document.activeElement).not.toBe(campo(f));
  });

  it('D6 não mexe no estado: nenhum POST sai ao abrir com o foco', async () => {
    await abrir(detalheConversa({ estado: 'humano' }), '/atendimento/10?foco=envio');
    http.expectNone((r) => r.method !== 'GET');
  });

  it('D6 se o primeiro carregamento falha, o foco vem quando o "Tentar de novo" der certo', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento/10?foco=envio');
    pedidoDetalhe().flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
    const f = h.fixture as ComponentFixture<unknown>;
    await bombear(f);
    el(f).querySelector<HTMLButtonElement>('.otz-estado button')!.click();
    pedidoDetalhe().flush(detalheConversa({ estado: 'humano' }));
    await bombear(f);
    expect(document.activeElement).toBe(campo(f));
  });

  it('D6 quem só pode ver (sem atendimento_envio) não tem campo: ?foco=envio não quebra a tela', async () => {
    comoUsuario({ atendimento_conversas: 'ver' });
    const f = await abrir(detalheConversa({ estado: 'humano' }), '/atendimento/10?foco=envio');
    expect(campo(f)).toBeNull();
    expect(texto(el(f))).toContain('Histórico');
  });
});

describe('CA39.10 contagem de caracteres no envio da conversa (pontos de código, limite 10.000)', () => {
  const contador = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('#atendimento-envio-contador'));
  const enviar = (f: ComponentFixture<unknown>) =>
    el(f).querySelector<HTMLButtonElement>('.atendimento-conversa__envio-acoes button[type="submit"]')!;

  const casos: [string, string, number][] = [
    ['emoji simples', '😀😀😀', 3],
    ['família com ZWJ (3 emojis + 2 ZWJ)', '👨‍👩‍👧', 5],
    ['bandeira (2 indicadores regionais)', '🇧🇷', 2],
    ['é decomposto (e + acento combinante)', 'é', 2],
    ['acentos e RTL', 'ação مرحبا', 10],
    ['só ASCII', 'oi', 2],
  ];
  for (const [nome, valor, esperado] of casos) {
    it(`CA39.10 ${nome}: ${esperado}/10000, como len() do servidor`, async () => {
      const f = await abrir();
      digitar(f, valor);
      await bombear(f);
      expect(contador(f)).toBe(`${esperado}/10000`);
    });
  }

  it('CA39.10 10.000 emojis (20.000 unidades UTF-16) cabem: contador 10000/10000 e Enviar habilitado', async () => {
    const f = await abrir();
    digitar(f, '😀'.repeat(10000));
    await bombear(f);
    expect(contador(f)).toBe('10000/10000');
    expect(enviar(f).disabled).toBe(false);
    expect(el(f).querySelector('.otz-campo--invalido')).toBeNull();
  });

  it('CA39.10 10.001 emojis passam do limite: Enviar desabilitado e o campo marcado como inválido', async () => {
    const f = await abrir();
    digitar(f, '😀'.repeat(10001));
    await bombear(f);
    expect(enviar(f).disabled).toBe(true);
    expect(el(f).querySelector('.otz-campo--invalido')).not.toBeNull();
  });

  it('CA39.10 só espaços: Enviar desabilitado', async () => {
    const f = await abrir();
    digitar(f, '   \n  ');
    await bombear(f);
    expect(enviar(f).disabled).toBe(true);
  });

  it('CA39.10 o servidor faz strip() do Python: 10.000 letras + U+0085 (NEL) são aceitas; o painel deve habilitar Enviar', async () => {
    const f = await abrir();
    digitar(f, 'a'.repeat(10000) + '\u0085');
    await bombear(f);
    expect(enviar(f).disabled).toBe(false);
  });

  it('CA39.10 o servidor NÃO tira U+FEFF: 10.000 letras + BOM são 10001 e o servidor recusa; o painel deve bloquear', async () => {
    const f = await abrir();
    digitar(f, 'a'.repeat(10000) + '﻿');
    await bombear(f);
    expect(enviar(f).disabled).toBe(true);
  });

  it('CA39.10 o contador mostra a mesma contagem que o servidor usa (texto aparado): 10.000 emojis + "\\n" = 10000/10000', async () => {
    const f = await abrir();
    digitar(f, '😀'.repeat(10000) + '\n');
    await bombear(f);
    // o servidor faz strip() e conta 10000; o envio é aceito e o contador não pode mostrar estouro
    expect(enviar(f).disabled).toBe(false);
    expect(contador(f)).toBe('10000/10000');
  });
});
