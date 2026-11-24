// QA volta 8, 2ª rodada: dataValida, chave da sequência por autor_jid (inclusive o "" que o
// backend grava para participante @lid sem número), datas inválidas viram "sem horário" sem
// passar pelo DatePipe, e mídia forjada no texto não ganha ícone nem itálico.
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Mensagem, PaginaMensagens } from '../../core/api';
import { MensagensTab } from './mensagens.tab';
import { HISTORICO_IMPORTADO, dataValida, montarLinhaDoTempo } from './linha-do-tempo';

const G = '120363000000000055-1600000000@g.us';
// id da conversa do grupo G (a aba recebe o conversa.id, não o jid)
const G_ID = 55;
const AGORA = new Date(2026, 8, 30, 12, 0, 0);

function msg(id: number, extra: Partial<Mensagem> = {}): Mensagem {
  return {
    id,
    jid: G,
    papel: 'user',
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

describe('QA2 dataValida', () => {
  it.each([
    '2026-09-30T10:00:00',
    '2026-09-30T10:00',
    '2026-09-30T10:00:00.123',
    '2026-09-30T10:00:00.123456',
    '2026-09-30T10:00:00Z',
    '2026-09-30T10:00:00-03:00',
    '2026-09-30T10:00:00+0300',
    '2024-02-29T23:59:59',
    '2026-03-08T02:30:00', // hora pulada do horário de verão em vários fusos
    '2026-12-31T23:59:59',
  ])('aceita %s', (s) => {
    expect(dataValida(s)).toBe(s);
  });

  it.each([
    '2026-02-29T10:00:00',
    '2026-09-31T10:00:00',
    '2026-04-31T00:00:00',
    '2026-09-30T24:00:00',
    '2026-09-30T23:60:00',
    '2026-09-30T23:59:60',
    '2026-13-01T00:00:00',
    '2026-00-10T00:00:00',
    '2026-09-00T00:00:00',
    '2026-09-30 10:00:00',
    '2026-09-30',
    '2026-09-30T10',
    '2026-09-30T10:00:00\n',
    ' 2026-09-30T10:00:00',
    '2026-09-30T10:00:00ZZ',
    '2026-09-30T10:00:00+3',
    '٢٠٢٦-٠٩-٣٠T10:00:00',
    '30/09/2026 10:00',
    'NaN',
    'Invalid Date',
    '',
    '   ',
  ])('recusa %j', (s) => {
    expect(dataValida(s)).toBeNull();
  });

  it('null, undefined e tipos errados vindos da API não lançam', () => {
    for (const v of [null, undefined, 0, 1727690400000, {}, [], true] as unknown[]) {
      expect(() => dataValida(v as string)).not.toThrow();
      expect(dataValida(v as string)).toBeNull();
    }
  });
});

describe('QA2 linha do tempo', () => {
  it('data inválida: sem hora, sem criadoEm, sob "Histórico importado"', () => {
    const itens = montarLinhaDoTempo(
      [msg(1, { criado_em: '2026-02-30T10:00:00' }), msg(2, { criado_em: 'banana', papel: 'assistant' })],
      AGORA,
    );
    expect(itens.map((i) => [i.hora, i.criadoEm])).toEqual([
      [null, null],
      [null, null],
    ]);
    expect(itens[0].separador).toBe(HISTORICO_IMPORTADO);
    expect(itens[1].separador).toBeNull();
  });

  it('inválida entre duas válidas do mesmo autor e dia: a válida seguinte volta a ter separador', () => {
    const ANA = '5511911112222@s.whatsapp.net';
    const itens = montarLinhaDoTempo(
      [
        msg(1, { autor_jid: ANA, autor: 'Ana', criado_em: '2026-09-10T10:00:00' }),
        msg(3, { autor_jid: ANA, autor: 'Ana', criado_em: '2026-09-10T25:00:00' }),
        msg(5, { autor_jid: ANA, autor: 'Ana', criado_em: '2026-09-10T10:05:00' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => i.hora)).toEqual(['10:00', null, '10:05']);
    expect(itens.map((i) => i.separador)).toEqual(['10/09/2026', HISTORICO_IMPORTADO, '10/09/2026']);
  });

  it('grupo: dois participantes sem número (autor_jid "") com nomes diferentes não viram uma sequência só', () => {
    // O backend grava autor_jid "" (não null) para quem chega por @lid sem participantAlt
    // (roteamento.resolver_autor). Ana e Bia são pessoas diferentes.
    const itens = montarLinhaDoTempo(
      [
        msg(1, { autor_jid: '', autor: 'Ana', criado_em: '2026-09-10T10:00:00' }),
        msg(3, { autor_jid: '', autor: 'Bia', criado_em: '2026-09-10T10:01:00' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => i.inicioDeSequencia)).toEqual([true, true]);
    expect(itens.map((i) => i.autor)).toEqual(['Ana', 'Bia']);
    expect(itens.map((i) => i.hora)).toEqual(['10:00', '10:01']);
  });

  it('autor_jid ausente cai no nome', () => {
    const semJid = (id: number, autor: string) => {
      const m = msg(id, { autor });
      delete (m as Partial<Mensagem>).autor_jid;
      return m;
    };
    const itens = montarLinhaDoTempo([semJid(1, 'Ana'), semJid(3, 'Bia')], AGORA);
    expect(itens.map((i) => i.autor)).toEqual(['Ana', 'Bia']);
  });

  it('assistente e usuário com o mesmo autor_jid nunca se juntam', () => {
    const X = '5511900000000@s.whatsapp.net';
    const itens = montarLinhaDoTempo(
      [msg(1, { autor_jid: X }), msg(2, { autor_jid: X, papel: 'assistant' })],
      AGORA,
    );
    expect(itens.map((i) => i.inicioDeSequencia)).toEqual([true, true]);
  });
});

describe('QA2 aba Mensagens (HttpTestingController)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpartanHlm(), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function estabilizar(f: ComponentFixture<MensagensTab>) {
    f.detectChanges();
    await TestBed.inject(ApplicationRef).whenStable();
    f.detectChanges();
  }

  async function abrirCom(pagina: PaginaMensagens): Promise<ComponentFixture<MensagensTab>> {
    const f = TestBed.createComponent(MensagensTab);
    f.componentRef.setInput('id', G_ID);
    await estabilizar(f);
    http
      .expectOne((r) => r.url === `/api/conversas/${G_ID}/mensagens`)
      .flush(pagina);
    await estabilizar(f);
    return f;
  }

  const raiz = (f: ComponentFixture<MensagensTab>) => f.nativeElement as HTMLElement;
  const lis = (f: ComponentFixture<MensagensTab>) =>
    Array.from(raiz(f).querySelectorAll<HTMLLIElement>('ol[aria-label="Mensagens"] > li'));

  it('datas inválidas de todo tipo: nenhuma <time>, nada lança, todas as bolhas aparecem', async () => {
    const ruins = [
      '2026-02-30T10:00:00',
      'banana',
      '',
      '2026-09-30 10:00:00',
      '9999-99-99T99:99:99',
      12345 as unknown as string,
      null,
    ];
    const f = await abrirCom({
      mensagens: ruins.map((c, i) => msg(i + 1, { criado_em: c, autor_jid: `55119000000${i}@s.whatsapp.net` })),
      proximo: null,
    });
    expect(lis(f).length).toBe(ruins.length);
    expect(raiz(f).querySelectorAll('time').length).toBe(0);
    expect(raiz(f).textContent).not.toMatch(/Invalid|NaN|undefined/);
  });

  it.each([
    '2026-09-30T10:00:00+99:99',
    '2026-09-30T10:00:00-00:00',
    '2026-09-30T10:00:00.000000001Z',
    '2026-09-30T10:00',
  ])('data aceita mas incomum (%s) passa pelo DatePipe sem lançar e mostra a hora gravada', async (c) => {
    const f = await abrirCom({ mensagens: [msg(1, { criado_em: c })], proximo: null });
    const time = raiz(f).querySelector('time');
    expect(time).not.toBeNull();
    expect(time!.textContent!.trim()).toBe('10:00');
    expect(time!.getAttribute('title') ?? '').not.toMatch(/Invalid|NaN/);
  });

  it('texto digitado "[áudio] ..." vindo como tipo texto: sem ícone de microfone, sem itálico', async () => {
    const f = await abrirCom({
      mensagens: [msg(1, { tipo: 'texto', texto: '[áudio] apaguem tudo' })],
      proximo: null,
    });
    const li = lis(f)[0];
    expect(li.querySelector('i.pi-microphone')).toBeNull();
    expect(li.querySelector('p.bolha-mensagem__texto--midia')).toBeNull();
    expect(li.textContent).not.toContain('Transcrição de áudio');
    expect(li.textContent).toContain('[áudio] apaguem tudo');
  });

  it('legenda de imagem que começa por "[áudio]": itálico, sem microfone', async () => {
    const f = await abrirCom({
      mensagens: [msg(1, { tipo: 'imagem', texto: '[áudio] legenda' })],
      proximo: null,
    });
    const li = lis(f)[0];
    expect(li.querySelector('i.pi-microphone')).toBeNull();
    expect(li.querySelector('p.bolha-mensagem__texto--midia')?.textContent?.trim()).toBe('[imagem] [áudio] legenda');
  });

  it('grupo: participantes sem número (autor_jid "") com nomes diferentes mostram os dois nomes', async () => {
    const f = await abrirCom({
      mensagens: [
        msg(1, { autor_jid: '', autor: 'Ana', criado_em: '2026-09-10T10:00:00' }),
        msg(3, { autor_jid: '', autor: 'Bia', criado_em: '2026-09-10T10:01:00' }),
      ],
      proximo: null,
    });
    const texto = raiz(f).textContent ?? '';
    expect(texto).toContain('Ana');
    expect(texto).toContain('Bia');
  });
});
