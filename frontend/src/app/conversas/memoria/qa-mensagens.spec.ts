// QA volta 8: aba Mensagens. Tenta quebrar a linha do tempo (autor homônimo, data inválida,
// virada de dia/ano, sem horário no meio, milhares de mensagens), a renderização (XSS, RTL,
// rótulos visíveis, mídia forjada), a rolagem (abre no fim, não pula ao carregar antigas) e os
// estados (vazio, erro, jid com @ e hífen) com a API simulada pelo HttpTestingController.
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Mensagem, PaginaMensagens } from '../../core/api';
import { MensagensTab } from './mensagens.tab';
import { HISTORICO_IMPORTADO, montarLinhaDoTempo, rotuloDoDia } from './linha-do-tempo';

const G = '120363000000000077-1600000000@g.us';
const AGORA = new Date(2026, 8, 30, 12, 0, 0);
const ANA = '5511911112222@s.whatsapp.net';
const OUTRA_ANA = '5511933334444@s.whatsapp.net';
// A aba recebe o conversa.id; cada jid de conversa usado aqui tem um id fixo.
const IDS: Record<string, number> = { [G]: 77, '5521977770000@s.whatsapp.net': 21 };

function msg(id: number, extra: Partial<Mensagem> = {}): Mensagem {
  return {
    id,
    jid: G,
    papel: id % 2 ? 'user' : 'assistant',
    autor_jid: null,
    autor_nome: null,
    conteudo: `cru ${id}`,
    criado_em: '2026-09-10T10:00:00',
    tipo: 'texto',
    autor: null,
    texto: `mensagem ${id}`,
    ...extra,
  };
}

describe('QA linha do tempo', () => {
  it('grupo: duas pessoas com o mesmo nome são autores diferentes e quebram a sequência', () => {
    const itens = montarLinhaDoTempo(
      [
        msg(1, { papel: 'user', autor: 'Ana', autor_jid: ANA, criado_em: '2026-09-10T10:00:00' }),
        msg(3, { papel: 'user', autor: 'Ana', autor_jid: OUTRA_ANA, criado_em: '2026-09-10T10:01:00' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => i.autor)).toEqual(['Ana', 'Ana']);
    expect(itens.map((i) => i.hora)).toEqual(['10:00', '10:01']);
    expect(itens.map((i) => i.inicioDeSequencia)).toEqual([true, true]);
  });

  it('mesmo autor_jid, nome trocado no meio: continua a mesma pessoa só se o jid bate', () => {
    const itens = montarLinhaDoTempo(
      [
        msg(1, { papel: 'user', autor: 'Ana', autor_jid: ANA }),
        msg(3, { papel: 'user', autor: null, autor_jid: OUTRA_ANA }),
      ],
      AGORA,
    );
    expect(itens[1].inicioDeSequencia).toBe(true);
  });

  it.each([
    ['31/12/2025 10:00'],
    ['lixo'],
    ['2026-02-30T10:00:00'],
    ['T10:00'],
  ])('data inválida (%s) não vira "undefined" no separador', (criado) => {
    const [item] = montarLinhaDoTempo([msg(1, { criado_em: criado })], AGORA);
    expect(item.separador ?? '').not.toContain('undefined');
    expect(item.separador ?? '').not.toContain('NaN');
  });

  it('virada de dia à meia-noite: 23:59 de ontem é "Ontem", 00:00 de hoje é "Hoje"', () => {
    const agora = new Date(2026, 8, 30, 0, 0, 30);
    const itens = montarLinhaDoTempo(
      [msg(1, { criado_em: '2026-09-29T23:59:59' }), msg(3, { criado_em: '2026-09-30T00:00:00' })],
      agora,
    );
    expect(itens.map((i) => i.separador)).toEqual(['Ontem', 'Hoje']);
  });

  it('virada de ano e de mês', () => {
    const agora = new Date(2027, 0, 1, 0, 5);
    expect(rotuloDoDia('2026-12-31', agora)).toBe('Ontem');
    expect(rotuloDoDia('2027-01-01', agora)).toBe('Hoje');
    expect(rotuloDoDia('2026-12-30', agora)).toBe('30/12/2026');
    expect(rotuloDoDia('2026-02-28', new Date(2026, 2, 1, 8))).toBe('Ontem');
  });

  it('data com fuso ou milissegundos: o dia e a hora são os gravados, sem conversão', () => {
    const [item] = montarLinhaDoTempo(
      [msg(1, { criado_em: '2026-09-29T23:30:00.123-03:00' })],
      AGORA,
    );
    expect(item.separador).toBe('Ontem');
    expect(item.hora).toBe('23:30');
  });

  it('sem horário no meio de mensagens datadas: separadores reaparecem corretamente', () => {
    const itens = montarLinhaDoTempo(
      [
        msg(1, { criado_em: '2026-09-29T10:00:00' }),
        msg(2, { criado_em: null }),
        msg(3, { criado_em: '2026-09-29T10:05:00' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => i.separador)).toEqual(['Ontem', HISTORICO_IMPORTADO, 'Ontem']);
    expect(itens[1].hora).toBeNull();
  });

  it('assistente nunca tem autor, mesmo que a API mande um', () => {
    const [item] = montarLinhaDoTempo([msg(2, { papel: 'assistant', autor: 'Rei' })], AGORA);
    expect(item.autor).toBeNull();
  });

  it('páginas duplicadas e fora de ordem: cada id uma vez, crescente', () => {
    const itens = montarLinhaDoTempo([msg(5), msg(3), msg(4), msg(1), msg(2)], AGORA);
    expect(itens.map((i) => i.mensagem.id)).toEqual([1, 2, 3, 4, 5]);
  });

  it('milhares de mensagens em tempo razoável', () => {
    const muitas = Array.from({ length: 5000 }, (_, i) =>
      msg(5000 - i, { criado_em: i % 7 ? '2026-09-10T10:00:00' : null }),
    );
    const t0 = performance.now();
    const itens = montarLinhaDoTempo(muitas, AGORA);
    expect(itens.length).toBe(5000);
    expect(performance.now() - t0).toBeLessThan(1000);
  });
});

describe('QA aba Mensagens (HttpTestingController)', () => {
  let http: HttpTestingController;
  // Rolagem simulada: o jsdom não faz layout. Cada <li> mede 100px.
  const topo = new WeakMap<Element, number>();
  let descAltura: PropertyDescriptor | undefined;
  let descTopo: PropertyDescriptor | undefined;

  beforeEach(() => {
    descAltura = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'scrollHeight');
    descTopo = Object.getOwnPropertyDescriptor(Element.prototype, 'scrollTop');
    Object.defineProperty(HTMLElement.prototype, 'scrollHeight', {
      configurable: true,
      get(this: HTMLElement) {
        return this.querySelectorAll('li').length * 100 + 40;
      },
    });
    Object.defineProperty(Element.prototype, 'scrollTop', {
      configurable: true,
      get(this: Element) {
        return topo.get(this) ?? 0;
      },
      set(this: Element, v: number) {
        topo.set(this, v);
      },
    });
    TestBed.configureTestingModule({
      providers: [provideSpartanHlm(), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    if (descAltura) Object.defineProperty(HTMLElement.prototype, 'scrollHeight', descAltura);
    else delete (HTMLElement.prototype as unknown as Record<string, unknown>)['scrollHeight'];
    if (descTopo) Object.defineProperty(Element.prototype, 'scrollTop', descTopo);
    http.verify();
  });

  async function estabilizar(f: ComponentFixture<MensagensTab>) {
    f.detectChanges();
    await TestBed.inject(ApplicationRef).whenStable();
    f.detectChanges();
  }

  async function abrir(jid = G): Promise<ComponentFixture<MensagensTab>> {
    const f = TestBed.createComponent(MensagensTab);
    f.componentRef.setInput('id', IDS[jid]);
    await estabilizar(f);
    return f;
  }

  function responder(pagina: PaginaMensagens, jid = G) {
    const req = http.expectOne((r) => r.url === `/api/conversas/${IDS[jid]}/mensagens`);
    req.flush(pagina);
    return req;
  }

  const raiz = (f: ComponentFixture<MensagensTab>) => f.nativeElement as HTMLElement;
  const lis = (f: ComponentFixture<MensagensTab>) =>
    Array.from(raiz(f).querySelectorAll<HTMLLIElement>('ol[aria-label="Mensagens"] > li'));
  const t = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const regiao = (f: ComponentFixture<MensagensTab>) =>
    raiz(f).querySelector<HTMLElement>('[role="region"]')!;

  function texto_visivel(el: Element): string {
    const clone = el.cloneNode(true) as HTMLElement;
    clone.querySelectorAll('.otz-sr-only').forEach((s) => s.remove());
    return t(clone);
  }

  it('jid com @ e hífen não entra na URL: vai o id da conversa, com limite', async () => {
    const f = await abrir();
    const req = http.expectOne((r) => r.url.endsWith('/mensagens'));
    expect(req.request.url).toBe(`/api/conversas/${IDS[G]}/mensagens`);
    expect(req.request.url).not.toContain('@');
    expect(req.request.params.get('limite')).toBe('50');
    expect(req.request.params.has('antes_de')).toBe(false);
    req.flush({ mensagens: [], proximo: null });
    await estabilizar(f);
  });

  it('conversa vazia: estado vazio, sem região de rolagem, sem "undefined"', async () => {
    const f = await abrir();
    responder({ mensagens: [], proximo: null });
    await estabilizar(f);
    expect(t(raiz(f))).toContain('Nenhuma mensagem');
    expect(regiao(f)).toBeNull();
    expect(t(raiz(f))).not.toContain('undefined');
  });

  it('erro 500 da API aparece na tela e "Tentar de novo" busca de novo', async () => {
    const f = await abrir();
    http
      .expectOne((r) => r.url.endsWith('/mensagens'))
      .flush({ detail: 'banco travado' }, { status: 500, statusText: 'Erro' });
    await estabilizar(f);
    const alerta = raiz(f).querySelector('[role="alert"]')!;
    expect(t(alerta)).toContain('banco travado');
    const botao = Array.from(raiz(f).querySelectorAll('button')).find((b) =>
      t(b).includes('Tentar de novo'),
    )!;
    botao.click();
    await estabilizar(f);
    responder({ mensagens: [msg(1)], proximo: null });
    await estabilizar(f);
    expect(lis(f).length).toBe(1);
  });

  it('resposta 422 (surrogate) da página não trava a tela', async () => {
    const f = await abrir();
    http
      .expectOne((r) => r.url.endsWith('/mensagens'))
      .flush({ detail: 'texto com caractere inválido (surrogate)' }, { status: 422, statusText: 'x' });
    await estabilizar(f);
    expect(t(raiz(f).querySelector('[role="alert"]'))).toContain('surrogate');
  });

  it('XSS: HTML no texto, no autor e no autor_jid aparece como texto, sem elementos', async () => {
    const f = await abrir();
    const hostil = '<img src=x onerror="window.__xss=1"><script>window.__xss=2</script>';
    responder({
      mensagens: [
        msg(1, { papel: 'user', texto: hostil, autor: '<b>Ana</b>', autor_jid: '<i>x</i>' }),
        msg(2, { papel: 'assistant', texto: hostil, tipo: 'imagem' }),
      ],
      proximo: null,
    });
    await estabilizar(f);
    const el = raiz(f);
    expect(el.querySelector('ol img, ol script, ol b, ol i:not(.pi)')).toBeNull();
    expect((window as unknown as Record<string, unknown>)['__xss']).toBeUndefined();
    const [u, a] = lis(f);
    expect(t(u)).toContain(hostil);
    expect(t(u)).toContain('<b>Ana</b>');
    expect(t(a.querySelector('p'))).toBe(`[imagem] ${hostil}`);
  });

  it('unicode: RTL, emoji compostos, NUL e texto enorme saem intactos', async () => {
    const f = await abrir();
    const rtl = '‮abc‬ שלום \u{1F468}‍\u{1F469}‍\u{1F467}';
    const enorme = 'x'.repeat(50000);
    responder({
      mensagens: [msg(1, { texto: rtl }), msg(2, { texto: enorme }), msg(3, { texto: 'a\u0000b' })],
      proximo: null,
    });
    await estabilizar(f);
    const ps = lis(f).map((li) => li.querySelector('p')!.textContent);
    expect(ps[0]).toBe(rtl);
    expect(ps[1]!.length).toBe(50000);
    expect(ps[2]).toContain('b');
  });

  // Spec 24b: a BolhaMensagem mostra quem fala numa tag visível (ícone e texto), com os rótulos do
  // PESSOAL; cada bolha tem o seu, uma vez só, e nada do vocabulário do atendimento.
  it('rótulo "Usuário"/"Assistente" na tag de cada bolha, sem o vocabulário do atendimento', async () => {
    const f = await abrir();
    responder({ mensagens: [msg(1), msg(2)], proximo: null });
    await estabilizar(f);
    const tags = lis(f).map((li) => Array.from(li.querySelectorAll('[data-autor]')));
    expect(tags.map((t) => t.length)).toEqual([1, 1]);
    expect(tags.map((t) => texto_visivel(t[0]))).toEqual(['Usuário', 'Assistente']);
    for (const t of tags) expect(t[0].querySelector('i.pi')?.getAttribute('aria-hidden')).toBe('true');
    expect(texto_visivel(raiz(f).querySelector('ol')!)).not.toMatch(/Cliente|Colaborador|IA/);
  });

  it('data inválida no criado_em não derruba a renderização', async () => {
    const f = await abrir();
    responder({ mensagens: [msg(1, { criado_em: '31/12/2025 10:00' }), msg(2)], proximo: null });
    expect(() => f.detectChanges()).not.toThrow();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(lis(f).length).toBe(2);
  });

  it('em grupo, homônimos (mesmo nome, jids diferentes) mostram o autor nas duas bolhas', async () => {
    const f = await abrir();
    responder({
      mensagens: [
        msg(1, { papel: 'user', autor: 'Ana', autor_jid: ANA }),
        msg(3, { papel: 'user', autor: 'Ana', autor_jid: OUTRA_ANA }),
      ],
      proximo: null,
    });
    await estabilizar(f);
    const [p1, p2] = lis(f);
    // Spec 40, D2: homônimos se distinguem pelo telefone formatado (o jid cru fica no title)
    expect(t(p1)).toContain('11 91111-2222');
    expect(t(p2)).toContain('11 93333-4444');
    expect(t(p1)).not.toContain(ANA);
  });

  it('abre rolado até o fim', async () => {
    const f = await abrir();
    responder({ mensagens: [msg(3), msg(2), msg(1)], proximo: 1 });
    await estabilizar(f);
    const r = regiao(f);
    expect(r).not.toBeNull();
    expect(r.scrollTop).toBe(r.scrollHeight);
    expect(r.scrollTop).toBeGreaterThan(0);
  });

  it('carregar anteriores não pula: a mesma mensagem fica no mesmo lugar da tela', async () => {
    const f = await abrir();
    responder({ mensagens: [msg(10), msg(9), msg(8)], proximo: 8 });
    await estabilizar(f);
    const r = regiao(f);
    // Usuário sobe até o topo
    r.scrollTop = 0;
    const alturaAntes = r.scrollHeight;
    const botao = Array.from(raiz(f).querySelectorAll('button')).find((b) =>
      t(b).includes('Carregar mais'),
    )!;
    botao.click();
    await estabilizar(f);
    const req = http.expectOne((q) => q.url.endsWith('/mensagens'));
    expect(req.request.params.get('antes_de')).toBe('8');
    req.flush({ mensagens: [msg(7), msg(6), msg(5), msg(4)], proximo: null });
    await estabilizar(f);
    const r2 = regiao(f);
    expect(r2).toBe(r);
    expect(r2.scrollHeight - r2.scrollTop).toBe(alturaAntes - 0);
    expect(r2.scrollTop).toBe(400);
    expect(lis(f).map((li) => li.querySelector('p')!.textContent)).toEqual(
      [4, 5, 6, 7, 8, 9, 10].map((i) => `mensagem ${i}`),
    );
    expect(t(raiz(f))).toContain('Início da conversa');
  });

  it('erro ao carregar anteriores mantém a conversa e permite tentar de novo', async () => {
    const f = await abrir();
    responder({ mensagens: [msg(3)], proximo: 3 });
    await estabilizar(f);
    Array.from(raiz(f).querySelectorAll('button'))
      .find((b) => t(b).includes('Carregar mais'))!
      .click();
    await estabilizar(f);
    http
      .expectOne((q) => q.url.endsWith('/mensagens'))
      .flush(null, { status: 0, statusText: 'Unknown Error' });
    await estabilizar(f);
    expect(lis(f).length).toBe(1);
    expect(t(raiz(f).querySelector('[role="alert"]'))).toContain('Sem conexão');
    const botao = Array.from(raiz(f).querySelectorAll('button')).find((b) =>
      t(b).includes('Carregar mais'),
    )!;
    expect(botao.disabled).toBe(false);
    botao.click();
    await estabilizar(f);
    responder({ mensagens: [msg(2)], proximo: null });
    await estabilizar(f);
    expect(lis(f).length).toBe(2);
  });

  it('trocar de conversa no meio da carga: a página atrasada da anterior é descartada', async () => {
    const f = await abrir();
    const primeira = http.expectOne((q) => q.url.endsWith('/mensagens'));
    const B = '5521977770000@s.whatsapp.net';
    f.componentRef.setInput('id', IDS[B]);
    await estabilizar(f);
    expect(primeira.cancelled).toBe(true);
    responder({ mensagens: [msg(1, { jid: B, texto: 'de B' })], proximo: null }, B);
    await estabilizar(f);
    expect(lis(f).map((li) => t(li.querySelector('p')))).toEqual(['de B']);
  });

  it('mídia: legenda só de espaços vira só "[imagem]"; áudio vazio ainda tem ícone', async () => {
    const f = await abrir();
    responder({
      mensagens: [msg(1, { tipo: 'imagem', texto: '   ' }), msg(3, { tipo: 'audio', texto: '' })],
      proximo: null,
    });
    await estabilizar(f);
    const [img, aud] = lis(f);
    expect(t(img.querySelector('p'))).toBe('[imagem]');
    expect(aud.querySelector('i.pi-microphone')).not.toBeNull();
  });

  it('tipo desconhecido vindo da API não vira itálico nem ícone', async () => {
    const f = await abrir();
    responder({
      mensagens: [msg(1, { tipo: 'video' as unknown as Mensagem['tipo'], texto: 'x' })],
      proximo: null,
    });
    await estabilizar(f);
    const [li] = lis(f);
    expect(li.querySelector('i.pi-microphone')).toBeNull();
    expect(li.querySelector('p')!.classList).not.toContain('bolha-mensagem__texto--midia');
    expect(t(li.querySelector('p'))).toBe('x');
  });

  it('separador "Histórico importado" aparece uma vez para o bloco sem horário', async () => {
    const f = await abrir();
    responder({
      mensagens: Array.from({ length: 50 }, (_, i) => msg(i + 1, { criado_em: null })),
      proximo: null,
    });
    await estabilizar(f);
    const n = (t(raiz(f)).match(/Histórico importado/g) ?? []).length;
    expect(n).toBe(1);
    expect(raiz(f).querySelectorAll('time').length).toBe(0);
  });
});
