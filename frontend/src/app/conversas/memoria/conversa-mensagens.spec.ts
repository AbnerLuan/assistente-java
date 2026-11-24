// Aba Mensagens como conversa: bolhas alternadas, ordem cronológica, hora só na última de uma
// sequência, separador de dia (e "Histórico importado" para o que veio sem horário), imagem em
// itálico com o marcador, ícone de transcrição no áudio e autor em grupo.
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Mensagem, PaginaMensagens } from '../../core/api';
import { ConversasService } from '../conversas.service';
import { MensagensTab } from './mensagens.tab';
import { HISTORICO_IMPORTADO, montarLinhaDoTempo, rotuloDoDia } from './linha-do-tempo';

const G = '120363000000000077@g.us';
// id da conversa do grupo G (a aba recebe o conversa.id, não o jid)
const G_ID = 77;
const AGORA = new Date(2026, 8, 30, 12, 0, 0);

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

describe('linha do tempo', () => {
  it('ordena por id, qualquer que seja a ordem das páginas', () => {
    const itens = montarLinhaDoTempo([msg(3), msg(1), msg(2)], AGORA);
    expect(itens.map((i) => i.mensagem.id)).toEqual([1, 2, 3]);
  });

  it('sequência do mesmo autor: hora só na última, autor só na primeira', () => {
    const ana = { papel: 'user' as const, autor: 'Ana', autor_jid: '5511911112222@s.whatsapp.net' };
    const itens = montarLinhaDoTempo(
      [
        msg(1, { ...ana, criado_em: '2026-09-10T10:00:00' }),
        msg(2, { ...ana, criado_em: '2026-09-10T10:01:00' }),
        msg(3, { papel: 'user', autor: 'Bel', autor_jid: '5511933334444@s.whatsapp.net', criado_em: '2026-09-10T10:02:00' }),
        msg(4, { papel: 'assistant', criado_em: '2026-09-10T10:03:00' }),
        msg(5, { papel: 'assistant', criado_em: '2026-09-10T10:04:00' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => i.hora)).toEqual([null, '10:01', '10:02', null, '10:04']);
    expect(itens.map((i) => i.autor)).toEqual(['Ana', null, 'Bel', null, null]);
    expect(itens.map((i) => i.inicioDeSequencia)).toEqual([true, false, true, true, false]);
  });

  it('separador a cada dia novo: Hoje, Ontem ou a data; sem horário vira Histórico importado', () => {
    const itens = montarLinhaDoTempo(
      [
        msg(1, { criado_em: null }),
        msg(2, { criado_em: null }),
        msg(3, { criado_em: '2025-09-02T11:15:00' }),
        msg(4, { criado_em: '2025-09-02T11:16:00' }),
        msg(5, { criado_em: '2026-09-29T07:00:00' }),
        msg(6, { criado_em: '2026-09-30T08:00:00' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => i.separador)).toEqual([
      HISTORICO_IMPORTADO,
      null,
      '02/09/2025',
      null,
      'Ontem',
      'Hoje',
    ]);
    // Sem horário não inventa hora
    expect(itens[0].hora).toBeNull();
    expect(itens[1].hora).toBeNull();
  });

  it('virada de dia quebra a sequência mesmo com o mesmo autor', () => {
    const itens = montarLinhaDoTempo(
      [
        msg(1, { papel: 'user', criado_em: '2026-09-28T23:59:00' }),
        msg(3, { papel: 'user', criado_em: '2026-09-29T00:01:00' }),
      ],
      AGORA,
    );
    expect(itens.map((i) => i.hora)).toEqual(['23:59', '00:01']);
  });

  it('sem os campos derivados, cai no conteúdo cru', () => {
    const [item] = montarLinhaDoTempo(
      [{ ...msg(1), tipo: undefined, texto: undefined, autor: undefined }],
      AGORA,
    );
    expect(item.texto).toBe('cru 1');
    expect(item.tipo).toBe('texto');
    expect(item.autor).toBeNull();
  });

  it('rotuloDoDia', () => {
    expect(rotuloDoDia(null, AGORA)).toBe('Histórico importado');
    expect(rotuloDoDia('2026-09-30', AGORA)).toBe('Hoje');
    expect(rotuloDoDia('2026-09-29', AGORA)).toBe('Ontem');
    expect(rotuloDoDia('2026-01-05', AGORA)).toBe('05/01/2026');
  });
});

class ConversasFalso {
  pagina: PaginaMensagens = { mensagens: [], proximo: null };
  mensagens(): Observable<PaginaMensagens> {
    return of(this.pagina);
  }
}

describe('aba Mensagens como conversa', () => {
  let falso: ConversasFalso;

  beforeEach(() => {
    falso = new ConversasFalso();
    TestBed.configureTestingModule({
      providers: [provideSpartanHlm(), { provide: ConversasService, useValue: falso }],
    });
  });

  async function abrir(mensagens: Mensagem[]): Promise<ComponentFixture<MensagensTab>> {
    // A API manda as mais novas primeiro
    falso.pagina = { mensagens: [...mensagens].sort((a, b) => b.id - a.id), proximo: null };
    const f = TestBed.createComponent(MensagensTab);
    f.componentRef.setInput('id', G_ID);
    f.detectChanges();
    await TestBed.inject(ApplicationRef).whenStable();
    f.detectChanges();
    return f;
  }

  function itens(f: ComponentFixture<MensagensTab>): HTMLLIElement[] {
    return Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLLIElement>('ol[aria-label="Mensagens"] > li'),
    );
  }

  // Spec 24b: a bolha é a BolhaMensagem da aba Atendimento.
  function bolha(li: HTMLElement): HTMLElement {
    return li.querySelector<HTMLElement>('.bolha-mensagem')!;
  }

  const t = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

  it('usuário de um lado, assistente do outro, cada um com a tag do autor', async () => {
    const f = await abrir([msg(1), msg(2)]);
    const [u, a] = itens(f);
    expect(u.getAttribute('data-lado')).toBe('contato');
    expect(bolha(u).classList).toContain('bolha-mensagem--contato');
    expect(t(bolha(u).querySelector('[data-autor]'))).toBe('Usuário');
    expect(a.getAttribute('data-lado')).toBe('ia');
    expect(bolha(a).classList).toContain('bolha-mensagem--ia');
    expect(t(bolha(a).querySelector('[data-autor]'))).toBe('Assistente');
  });

  it('mais antiga em cima; a região rolável da conversa existe e é focável', async () => {
    const f = await abrir([msg(2), msg(1), msg(3)]);
    expect(itens(f).map((li) => t(li.querySelector('p')))).toEqual([
      'mensagem 1',
      'mensagem 2',
      'mensagem 3',
    ]);
    const regiao = (f.nativeElement as HTMLElement).querySelector('[role="region"]')!;
    expect(regiao.getAttribute('tabindex')).toBe('0');
    expect(regiao.classList).toContain('mensagens__rolagem');
    expect(t(f.nativeElement)).not.toContain('Mais recentes primeiro');
  });

  it('hora dentro da bolha, em --muted, só na última da sequência', async () => {
    const f = await abrir([
      msg(1, { papel: 'assistant', criado_em: '2026-09-10T10:00:00' }),
      msg(2, { papel: 'assistant', criado_em: '2026-09-10T10:05:00' }),
    ]);
    const [primeira, segunda] = itens(f);
    expect(primeira.querySelector('time')).toBeNull();
    const hora = segunda.querySelector('time')!;
    expect(t(hora)).toBe('10:05');
    expect(hora.classList).toContain('bolha-mensagem__hora');
    expect(bolha(segunda).contains(hora)).toBe(true);
  });

  it('separador de data centralizado entre os dias; importado sem horário sob "Histórico importado"', async () => {
    const f = await abrir([
      msg(1, { criado_em: null }),
      msg(2, { criado_em: null }),
      msg(3, { criado_em: '2025-09-02T11:15:00' }),
    ]);
    const [a, b, c] = itens(f);
    expect(t(a)).toContain('Histórico importado');
    expect(a.querySelector('time')).toBeNull();
    expect(b.querySelector('time')).toBeNull();
    expect(t(b)).not.toContain('Histórico importado');
    expect(t(c)).toContain('02/09/2025');
    expect(t(c.querySelector('time'))).toBe('11:15');
  });

  it('imagem: marcador [imagem] com a legenda, em itálico', async () => {
    const f = await abrir([
      msg(1, { tipo: 'imagem', texto: 'um gato' }),
      msg(3, { tipo: 'imagem', texto: '' }),
    ]);
    const [com, sem] = itens(f).map((li) => li.querySelector('p')!);
    expect(t(com)).toBe('[imagem] um gato');
    expect(com.classList).toContain('bolha-mensagem__texto--midia');
    expect(t(sem)).toBe('[imagem]');
  });

  it('áudio: ícone antes do texto e aviso de transcrição para leitor de tela', async () => {
    const f = await abrir([msg(1, { tipo: 'audio', texto: 'me lembra' }), msg(3)]);
    const [audio, texto] = itens(f);
    const icone = audio.querySelector('i.pi-microphone')!;
    expect(icone).not.toBeNull();
    expect(icone.getAttribute('aria-hidden')).toBe('true');
    const conteudo = audio.querySelector('.bolha-mensagem__conteudo')!;
    expect(icone.compareDocumentPosition(conteudo) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(t(audio)).toContain('Transcrição de áudio');
    expect(audio.querySelector('p')!.classList).not.toContain('bolha-mensagem__texto--midia');
    expect(texto.querySelector('i.pi-microphone')).toBeNull();
  });

  it('grupo: autor acima da primeira bolha da sequência, nunca nas do assistente', async () => {
    const ana = { papel: 'user' as const, autor: 'Ana', autor_jid: '5511911112222@s.whatsapp.net' };
    const f = await abrir([msg(1, ana), msg(3, ana), msg(4, { papel: 'assistant' })]);
    const [p1, p2, r] = itens(f);
    const rotulo = Array.from(p1.children).find((c) => t(c).startsWith('Ana'))!;
    expect(rotulo).toBeDefined();
    expect(t(rotulo)).toContain('Ana');
    expect(rotulo.compareDocumentPosition(bolha(p1)) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(t(p2)).not.toContain('Ana');
    expect(t(r)).not.toContain('Ana');
  });

  it('nada da conversa usa as cores de estado', async () => {
    const f = await abrir([msg(1, { tipo: 'audio' }), msg(2), msg(3, { criado_em: null })]);
    for (const e of Array.from((f.nativeElement as HTMLElement).querySelectorAll('*'))) {
      expect(e.getAttribute('class') ?? '').not.toMatch(/-(live|halt)\b/);
    }
  });
});
