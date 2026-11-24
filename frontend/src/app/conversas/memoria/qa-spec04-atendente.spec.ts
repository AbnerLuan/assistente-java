// QA da spec 04 (painel): papel 'atendente' e tipo 'midia' na memória da conversa (perfil PESSOAL
// ou ATENDIMENTO). A linha do tempo ganhou o terceiro lado; a aba Mensagens não pode quebrar com
// ele (nem com papel desconhecido), e o atendente não pode herdar autor/hora/sequência do contato
// nem da IA.
import { provideMarkdown } from 'ngx-markdown';
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Observable, of } from 'rxjs';
import { Mensagem, PaginaMensagens } from '../../core/api';
import { ConversasService } from '../conversas.service';
import { ladoDe, montarLinhaDoTempo } from './linha-do-tempo';
import { MensagensTab } from './mensagens.tab';

const JID = '5542999990010@s.whatsapp.net';
const AGORA = new Date(2026, 9, 16, 12, 0, 0);

function msg(id: number, papel: Mensagem['papel'], extra: Partial<Mensagem> = {}): Mensagem {
  return {
    id,
    jid: JID,
    papel,
    autor_jid: papel === 'user' ? JID : null,
    autor_nome: null,
    conteudo: `cru ${id}`,
    criado_em: `2026-10-16T09:${String(id).padStart(2, '0')}:00`,
    tipo: 'texto',
    autor: papel === 'user' ? 'Maria' : null,
    texto: `texto ${id}`,
    ...extra,
  };
}

// -------------------------------------------------------------------------------------------
describe('Spec 04 linha do tempo: três lados', () => {
  it('ladoDe: user → contato, atendente → atendente, assistant e desconhecidos → ia', () => {
    expect(ladoDe('user')).toBe('contato');
    expect(ladoDe('atendente')).toBe('atendente');
    expect(ladoDe('assistant')).toBe('ia');
    for (const x of ['', 'ATENDENTE', 'Atendente', ' atendente', 'system', 'user ']) expect(ladoDe(x)).toBe('ia');
  });

  it('atendente não é doUsuario, não leva autor, e quebra a sequência com IA e contato', () => {
    const itens = montarLinhaDoTempo(
      [msg(1, 'user'), msg(2, 'atendente'), msg(3, 'atendente'), msg(4, 'assistant'), msg(5, 'atendente'), msg(6, 'user')],
      AGORA,
    );
    expect(itens.map((i) => i.lado)).toEqual(['contato', 'atendente', 'atendente', 'ia', 'atendente', 'contato']);
    expect(itens.map((i) => i.doUsuario)).toEqual([true, false, false, false, false, true]);
    expect(itens.map((i) => i.inicioDeSequencia)).toEqual([true, true, false, true, true, true]);
    expect(itens.map((i) => i.autor)).toEqual(['Maria', null, null, null, null, 'Maria']);
    // Hora só na última de cada sequência.
    expect(itens.map((i) => i.hora)).toEqual(['09:01', null, '09:03', '09:04', '09:05', '09:06']);
  });

  it('atendente com autor/autor_jid preenchidos (como o backend grava) não vira "usuário"', () => {
    const itens = montarLinhaDoTempo([msg(1, 'atendente', { autor_jid: '5542000000000@s.whatsapp.net', autor: 'Loja' })], AGORA);
    expect(itens[0].doUsuario).toBe(false);
    expect(itens[0].autor).toBeNull();
  });

  it('tipo midia passa como "midia"; tipo ausente vira texto; texto ausente cai no conteudo', () => {
    const itens = montarLinhaDoTempo(
      [msg(1, 'user', { tipo: 'midia', texto: 'contrato.pdf' }), msg(2, 'atendente', { tipo: undefined, texto: undefined })],
      AGORA,
    );
    expect(itens[0].tipo).toBe('midia');
    expect(itens[1].tipo).toBe('texto');
    expect(itens[1].texto).toBe('cru 2');
  });
});

// -------------------------------------------------------------------------------------------
class ConversasFalso {
  pagina: PaginaMensagens = { mensagens: [], proximo: null };
  mensagens = vi.fn((): Observable<PaginaMensagens> => of(this.pagina));
}

describe('Spec 04 aba Mensagens: papel atendente na memória da conversa', () => {
  let falso: ConversasFalso;

  beforeEach(() => {
    falso = new ConversasFalso();
    TestBed.configureTestingModule({
      providers: [
      // Spec 24b: o Perfil renderiza com o DocsMarkdown (ngx-markdown)
      provideMarkdown(),provideSpartanHlm(), { provide: ConversasService, useValue: falso }],
    });
  });

  async function abrir(mensagens: Mensagem[]): Promise<ComponentFixture<MensagensTab>> {
    falso.pagina = { mensagens: [...mensagens].sort((a, b) => b.id - a.id), proximo: null };
    const f = TestBed.createComponent(MensagensTab);
    f.componentRef.setInput('id', 7);
    f.detectChanges();
    await TestBed.inject(ApplicationRef).whenStable();
    f.detectChanges();
    return f;
  }

  function itens(f: ComponentFixture<MensagensTab>): HTMLLIElement[] {
    return Array.from((f.nativeElement as HTMLElement).querySelectorAll<HTMLLIElement>('ol[aria-label="Mensagens"] > li'));
  }

  function texto(e: Element | null | undefined): string {
    return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
  }

  // Spec 24b: as bolhas são as da aba Atendimento (BolhaMensagem), com a tag do autor em texto e os
  // rótulos do PESSOAL.
  it('três lados: tag do autor e bolha próprios', async () => {
    const f = await abrir([msg(1, 'user'), msg(2, 'assistant'), msg(3, 'atendente')]);
    const [u, a, at] = itens(f);
    const tag = (li: HTMLElement) => texto(li.querySelector('[data-autor]'));
    expect(tag(u)).toBe('Usuário');
    expect(tag(a)).toBe('Assistente');
    expect(tag(at)).toBe('Atendente');
    const bolha = (li: HTMLElement) => li.querySelector<HTMLElement>('.bolha-mensagem')!;
    expect(bolha(at).classList).toContain('bolha-mensagem--atendente');
    expect(bolha(a).classList).toContain('bolha-mensagem--ia');
    expect(bolha(u).classList).toContain('bolha-mensagem--contato');
    f.destroy();
  });

  it('só atendente: renderiza sem autor e sem quebrar', async () => {
    const f = await abrir([msg(1, 'atendente', { texto: 'Olá 👋 مرحبا \x00 fim' })]);
    expect(itens(f).length).toBe(1);
    expect(texto(itens(f)[0])).toContain('Olá 👋 مرحبا');
    expect(texto(itens(f)[0])).not.toContain('Maria');
    f.destroy();
  });

  it('[mídia] com e sem legenda, em itálico; imagem continua "[imagem]"', async () => {
    const f = await abrir([
      msg(1, 'user', { tipo: 'midia', texto: 'video.mp4' }),
      msg(2, 'user', { tipo: 'midia', texto: '' }),
      msg(3, 'user', { tipo: 'imagem', texto: 'foto' }),
    ]);
    const ps = itens(f).map((li) => li.querySelector('.bolha-mensagem__texto')!);
    expect(texto(ps[0])).toBe('[mídia] video.mp4');
    expect(ps[0].classList).toContain('bolha-mensagem__texto--midia');
    expect(texto(ps[1])).toBe('[mídia]');
    expect(texto(ps[2])).toBe('[imagem] foto');
    f.destroy();
  });

  it('papel desconhecido vindo da API não derruba a aba: aparece como Assistente', async () => {
    const f = await abrir([msg(1, 'robo' as never), msg(2, 'user')]);
    expect(itens(f).length).toBe(2);
    expect(texto(itens(f)[0].querySelector('[data-autor]'))).toBe('Assistente');
    f.destroy();
  });

  it('autor do contato com emoji e nome enorme não vaza para o atendente seguinte', async () => {
    const nome = '🌸'.repeat(300);
    const f = await abrir([msg(1, 'user', { autor: nome }), msg(2, 'atendente')]);
    expect(texto(itens(f)[0])).toContain(nome);
    expect(texto(itens(f)[1])).not.toContain('🌸');
    f.destroy();
  });
});
