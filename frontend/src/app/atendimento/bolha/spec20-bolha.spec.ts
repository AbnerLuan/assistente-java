// QA da spec 20 (painel): bolha de mensagem de chat (app-bolha-mensagem), isolada. CA20.10: os três
// lados (cliente de um lado, IA e colaborador do outro), a tag do autor com ícone e texto em TODA
// bolha, o autor_nome quando vem (nulo, vazio, só espaços, unicode, HTML hostil, enorme), a hora em
// <time datetime> só com criado_em válido, áudio com "Transcrição de áudio:" para leitor de tela,
// imagem/mídia em itálico, texto hostil (HTML, RTL, emoji, \u0000) como texto, só classes do design
// system (CA20.1). Os itens vêm de montarLinhaDoTempo, como na tela.
import { Component, input } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Mensagem, PapelMensagem, TipoMensagem } from '../../core/api';
import { ItemDaConversa, montarLinhaDoTempo } from '../../conversas/memoria/linha-do-tempo';
import { BolhaMensagem } from './bolha-mensagem';

@Component({
  imports: [BolhaMensagem],
  template: `<app-bolha-mensagem [item]="item()" [autorNome]="autorNome()" />`,
})
class Hospedeiro {
  readonly item = input.required<ItemDaConversa>();
  readonly autorNome = input<string | null>(null);
}

function mensagem(
  papel: PapelMensagem,
  extra: Partial<Mensagem> = {},
): Mensagem {
  return {
    id: 1,
    jid: '',
    papel,
    autor_jid: null,
    autor_nome: null,
    conteudo: 'Oi, tudo bem?',
    criado_em: '2026-10-16T09:07:00',
    tipo: 'texto',
    autor: null,
    texto: 'Oi, tudo bem?',
    ...extra,
  };
}

function item(papel: PapelMensagem, extra: Partial<Mensagem> = {}): ItemDaConversa {
  return montarLinhaDoTempo([mensagem(papel, extra)], new Date(2026, 9, 16, 12, 0))[0];
}

function abrir(i: ItemDaConversa, autorNome: string | null = null): ComponentFixture<Hospedeiro> {
  const f = TestBed.createComponent(Hospedeiro);
  f.componentRef.setInput('item', i);
  f.componentRef.setInput('autorNome', autorNome);
  f.detectChanges();
  return f;
}

function raiz(f: ComponentFixture<unknown>): HTMLElement {
  return (f.nativeElement as HTMLElement).querySelector<HTMLElement>('.bolha-mensagem')!;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function tag(f: ComponentFixture<unknown>): HTMLElement {
  return raiz(f).querySelector<HTMLElement>('[data-autor]')!;
}

const LADOS: [PapelMensagem, string, string, string][] = [
  ['user', 'contato', 'Cliente', 'pi-comment'],
  ['assistant', 'ia', 'IA', 'pi-sparkles'],
  ['atendente', 'atendente', 'Colaborador', 'pi-user'],
];

beforeEach(() => TestBed.configureTestingModule({}));

describe('CA20.10 bolha: lados e tag do autor', () => {
  for (const [papel, lado, rotulo, icone] of LADOS) {
    it(`${papel}: data-lado="${lado}", tag "${rotulo}" com ${icone} e texto`, () => {
      const f = abrir(item(papel));
      expect(raiz(f).getAttribute('data-lado')).toBe(lado);
      expect(raiz(f).classList.contains(`bolha-mensagem--${lado}`)).toBe(true);
      const t = tag(f);
      expect(t.classList.contains('otz-tag')).toBe(true);
      expect(texto(t)).toBe(rotulo);
      const i = t.querySelector('i')!;
      expect(i.classList.contains('pi')).toBe(true);
      expect(i.classList.contains(icone)).toBe(true);
      expect(i.getAttribute('aria-hidden')).toBe('true');
    });
  }

  it('IA em otz-tag--concluido e colaborador em otz-tag--novo; cliente em outra variante', () => {
    expect(tag(abrir(item('assistant'))).classList.contains('otz-tag--concluido')).toBe(true);
    TestBed.resetTestingModule();
    expect(tag(abrir(item('atendente'))).classList.contains('otz-tag--novo')).toBe(true);
    TestBed.resetTestingModule();
    const cliente = tag(abrir(item('user')));
    expect(cliente.classList.contains('otz-tag--concluido')).toBe(false);
    expect(cliente.classList.contains('otz-tag--novo')).toBe(false);
  });

  it('cliente de um lado, IA e colaborador do outro: a classe do lado distingue os três', () => {
    const classes = LADOS.map(([papel]) => {
      TestBed.resetTestingModule();
      return Array.from(raiz(abrir(item(papel))).classList).sort().join(' ');
    });
    expect(new Set(classes).size).toBe(3);
  });

  it('papel fora do contrato cai do lado da IA, com a tag "IA" (nunca sem tag)', () => {
    const f = abrir(item('sistema' as PapelMensagem));
    expect(raiz(f).getAttribute('data-lado')).toBe('ia');
    expect(texto(tag(f))).toBe('IA');
  });

  it('só classes otz-, pi ou bolha-mensagem (CA20.1), sem hlm/brn nem ng-icon', () => {
    for (const [papel] of LADOS) {
      for (const tipo of ['texto', 'audio', 'imagem', 'midia'] as TipoMensagem[]) {
        TestBed.resetTestingModule();
        const f = abrir(item(papel, { tipo }), 'Maria Exemplo');
        const host = (f.nativeElement as HTMLElement).querySelector('app-bolha-mensagem')!;
        for (const e of [host, ...Array.from(host.querySelectorAll('*'))]) {
          for (const c of Array.from(e.classList)) {
            expect(/^(otz-|pi$|pi-|bolha-mensagem)/.test(c), `${papel}/${tipo} ${e.tagName}.${c}`).toBe(true);
          }
          for (const a of Array.from(e.attributes)) expect(/^(hlm|brn)/i.test(a.name)).toBe(false);
        }
        expect(host.querySelector('ng-icon, hlm-spinner')).toBeNull();
      }
    }
  });
});

describe('CA20.10 bolha: autor_nome', () => {
  it('aparece ao lado da tag quando vem', () => {
    const f = abrir(item('atendente'), 'Maria Exemplo');
    expect(texto(raiz(f).querySelector('.bolha-mensagem__autor'))).toBe('Maria Exemplo');
    // A tag continua dizendo quem é
    expect(texto(tag(f))).toBe('Colaborador');
  });

  for (const vazio of [null, '', '   ', '\n\t ']) {
    it(`some com autor_nome ${JSON.stringify(vazio)}`, () => {
      const f = abrir(item('atendente'), vazio);
      expect(raiz(f).querySelector('.bolha-mensagem__autor')).toBeNull();
      expect(texto(tag(f))).toBe('Colaborador');
    });
  }

  it('espaços em volta são aparados', () => {
    const f = abrir(item('user'), '   João Exemplo   ');
    expect(raiz(f).querySelector('.bolha-mensagem__autor')!.textContent).toBe('João Exemplo');
  });

  it('unicode (emoji, RTL, acentos) e HTML hostil aparecem como texto', () => {
    const nome = '<img src=x onerror=alert(1)> José 🌸 مريم';
    const f = abrir(item('user'), nome);
    expect(raiz(f).querySelector('img')).toBeNull();
    expect(texto(raiz(f).querySelector('.bolha-mensagem__autor'))).toBe(nome);
  });

  it('nome enorme (5000 caracteres) não quebra a bolha nem some com a tag', () => {
    const nome = 'Ana'.repeat(1700);
    const f = abrir(item('atendente'), nome);
    expect(raiz(f).querySelector('.bolha-mensagem__autor')!.textContent).toBe(nome);
    expect(texto(tag(f))).toBe('Colaborador');
  });

  it('troca do autor_nome para null depois de mostrado: o nome some', () => {
    const f = abrir(item('atendente'), 'Maria Exemplo');
    f.componentRef.setInput('autorNome', null);
    f.detectChanges();
    expect(raiz(f).querySelector('.bolha-mensagem__autor')).toBeNull();
  });
});

describe('CA20.10 bolha: hora', () => {
  it('criado_em válido: HH:mm em <time datetime> com o valor gravado', () => {
    const f = abrir(item('user', { criado_em: '2026-10-16T09:07:45' }));
    const t = raiz(f).querySelector('time')!;
    expect(t.getAttribute('datetime')).toBe('2026-10-16T09:07:45');
    expect(texto(t)).toBe('09:07');
  });

  it('criado_em com fuso: a hora não é convertida', () => {
    const f = abrir(item('assistant', { criado_em: '2026-10-16T23:59:00-03:00' }));
    expect(texto(raiz(f).querySelector('time'))).toBe('23:59');
  });

  for (const invalido of [null, '', 'ontem', 'não é uma data válida', '2026-10-16', '2026-02-30T10:00:00', '2026-10-16T25:99:00', '16/10/2026 09:07']) {
    it(`criado_em inválido (${JSON.stringify(invalido)}): sem <time> e sem hora inventada`, () => {
      const f = abrir(item('user', { criado_em: invalido }));
      expect(raiz(f).querySelector('time')).toBeNull();
      expect(texto(raiz(f).querySelector('.bolha-mensagem__cabecalho'))).toBe('Cliente');
    });
  }

  it('hora em toda bolha da sequência (não só na última)', () => {
    const itens = montarLinhaDoTempo(
      [
        mensagem('user', { id: 1, criado_em: '2026-10-16T09:01:00' }),
        mensagem('user', { id: 2, criado_em: '2026-10-16T09:02:00' }),
      ],
      new Date(2026, 9, 16, 12, 0),
    );
    for (const [i, hora] of [[0, '09:01'], [1, '09:02']] as const) {
      TestBed.resetTestingModule();
      const f = abrir(itens[i]);
      expect(texto(raiz(f).querySelector('time'))).toBe(hora);
    }
  });
});

describe('CA20.10 bolha: conteúdo', () => {
  it('áudio: pi-microphone oculto e "Transcrição de áudio:" só para leitor de tela', () => {
    const f = abrir(item('user', { tipo: 'audio', texto: 'quero um orçamento' }));
    const p = raiz(f).querySelector('.bolha-mensagem__texto')!;
    expect(p.querySelector('i.pi.pi-microphone')?.getAttribute('aria-hidden')).toBe('true');
    const sr = p.querySelector('.otz-sr-only');
    expect(texto(sr)).toBe('Transcrição de áudio:');
    // O Angular tira o espaço entre os elementos; o rótulo vem antes do texto.
    expect(texto(p)).toMatch(/^Transcrição de áudio:\s*quero um orçamento$/);
  });

  it('texto comum: sem microfone nem rótulo de áudio', () => {
    const f = abrir(item('user'));
    expect(raiz(f).querySelector('.pi-microphone')).toBeNull();
    expect(texto(raiz(f))).not.toContain('Transcrição');
  });

  for (const [tipo, prefixo] of [['imagem', '[imagem]'], ['midia', '[mídia]']] as const) {
    it(`${tipo}: "${prefixo} …" em itálico (classe de mídia)`, () => {
      const f = abrir(item('user', { tipo, texto: 'legenda' }));
      const p = raiz(f).querySelector('.bolha-mensagem__texto')!;
      expect(p.classList.contains('bolha-mensagem__texto--midia')).toBe(true);
      expect(texto(p)).toBe(`${prefixo} legenda`);
    });

    it(`${tipo} sem legenda: só "${prefixo}", sem espaço sobrando`, () => {
      const f = abrir(item('user', { tipo, texto: '' }));
      expect(raiz(f).querySelector('.bolha-mensagem__conteudo')!.textContent).toBe(prefixo);
    });
  }

  it('texto não é mídia: sem itálico', () => {
    const f = abrir(item('assistant'));
    expect(raiz(f).querySelector('.bolha-mensagem__texto--midia')).toBeNull();
  });

  it('texto hostil (HTML, script, RTL, emoji, \\u0000) aparece como texto', () => {
    const hostil = '<script>alert(1)</script><b>oi</b> ‮olá مرحبا 🌸👍🏽 \u0000 fim';
    const f = abrir(item('user', { texto: hostil }));
    expect(raiz(f).querySelector('script, b')).toBeNull();
    expect(raiz(f).querySelector('.bolha-mensagem__conteudo')!.textContent).toBe(hostil);
  });

  it('texto vazio: a bolha aparece com a tag', () => {
    const f = abrir(item('assistant', { texto: '', conteudo: '' }));
    expect(texto(tag(f))).toBe('IA');
    expect(raiz(f).querySelector('.bolha-mensagem__conteudo')!.textContent).toBe('');
  });
});
