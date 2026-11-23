// QA da spec 20 (painel): diálogo modal de confirmação do atendimento (DialogoConfirmacao +
// Confirmacao). CA20.14: abre com showModal(), role="alertdialog", aria-labelledby no título e
// aria-describedby na mensagem, foco inicial no Cancelar, Esc (evento cancel) e Cancelar emitem false,
// confirmar emite true, clicar no fundo não fecha, foco volta ao botão que abriu, cancelar a inscrição
// fecha o diálogo, perigo só com perigo: true. Ataques: duplo clique no confirmar, Esc depois de
// responder, dois diálogos seguidos e simultâneos, o host sai do document.body ao fechar (volta 1),
// quem abriu sumiu da página, título e mensagem hostis (HTML, RTL, emoji), mensagem só com quebras.
// O jsdom não implementa showModal/close: os métodos são substituídos no protótipo e restaurados.
import { TestBed } from '@angular/core/testing';
import { Subscription } from 'rxjs';
import { Confirmacao, PerguntaConfirmacao } from '../../shared/confirmacao';

type Metodo = PropertyDescriptor | undefined;

let originalShowModal: Metodo;
let originalClose: Metodo;
let showModal: ReturnType<typeof vi.fn>;
let close: ReturnType<typeof vi.fn>;
let abridor: HTMLButtonElement;
let inscricoes: Subscription[];

const PERGUNTA: PerguntaConfirmacao = {
  titulo: 'Bloquear contato',
  mensagem: 'Maria Exemplo fica silenciado em Loja: a IA nunca vai atender este contato neste número.',
  confirmar: 'Bloquear',
};

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function dialogos(): HTMLDialogElement[] {
  return Array.from(document.body.querySelectorAll<HTMLDialogElement>('dialog'));
}

function hosts(): Element[] {
  return Array.from(document.body.querySelectorAll('app-dialogo-confirmacao'));
}

function dialogo(): HTMLDialogElement {
  const d = dialogos().at(-1);
  if (!d) throw new Error('nenhum diálogo aberto');
  return d;
}

function botao(resposta: 'sim' | 'nao', d: HTMLDialogElement = dialogo()): HTMLButtonElement {
  return d.querySelector<HTMLButtonElement>(`button[data-resposta="${resposta}"]`)!;
}

function perguntar(p: PerguntaConfirmacao = PERGUNTA): { respostas: boolean[]; completo: () => boolean; sub: Subscription } {
  const respostas: boolean[] = [];
  let terminou = false;
  const sub = TestBed.inject(Confirmacao)
    .perguntar(p)
    .subscribe({
      next: (v) => respostas.push(v),
      complete: () => (terminou = true),
    });
  inscricoes.push(sub);
  return { respostas, completo: () => terminou, sub };
}

function esc(d: HTMLDialogElement = dialogo()): Event {
  const ev = new Event('cancel', { cancelable: true });
  d.dispatchEvent(ev);
  return ev;
}

beforeEach(() => {
  inscricoes = [];
  originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
  originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
  showModal = vi.fn(function (this: HTMLDialogElement) {
    this.setAttribute('open', '');
  });
  close = vi.fn(function (this: HTMLDialogElement) {
    this.removeAttribute('open');
    this.dispatchEvent(new Event('close'));
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', { configurable: true, writable: true, value: showModal });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', { configurable: true, writable: true, value: close });
  TestBed.configureTestingModule({});
  abridor = document.createElement('button');
  abridor.type = 'button';
  abridor.textContent = 'Bloquear contato';
  document.body.appendChild(abridor);
  abridor.focus();
});

afterEach(() => {
  inscricoes.forEach((s) => s.unsubscribe());
  abridor.remove();
  for (const h of hosts()) h.remove();
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
});

describe('CA20.14 diálogo: abertura e acessibilidade', () => {
  it('abre com showModal(), role="alertdialog", título e mensagem ligados por aria-labelledby/aria-describedby', () => {
    perguntar();
    expect(showModal).toHaveBeenCalledTimes(1);
    const d = dialogo();
    expect(d.hasAttribute('open')).toBe(true);
    expect(d.getAttribute('role')).toBe('alertdialog');
    const titulo = document.getElementById(d.getAttribute('aria-labelledby')!);
    const mensagem = document.getElementById(d.getAttribute('aria-describedby')!);
    expect(texto(titulo)).toBe('Bloquear contato');
    expect(texto(mensagem)).toBe(PERGUNTA.mensagem);
    expect(d.contains(titulo)).toBe(true);
    expect(d.contains(mensagem)).toBe(true);
  });

  it('o foco inicial vai para "Cancelar" (Enter por engano não confirma)', () => {
    perguntar();
    const cancelar = botao('nao');
    expect(texto(cancelar)).toBe('Cancelar');
    expect(document.activeElement).toBe(cancelar);
  });

  it('rótulo de cancelar personalizado e o de confirmar vêm da pergunta', () => {
    perguntar({ ...PERGUNTA, cancelar: 'Voltar', confirmar: 'Sim, bloquear' });
    expect(texto(botao('nao'))).toBe('Voltar');
    expect(texto(botao('sim'))).toBe('Sim, bloquear');
  });

  it('só tokens/classes otz-, pi ou o prefixo do componente (CA20.1)', () => {
    perguntar({ ...PERGUNTA, perigo: true });
    for (const e of [hosts()[0], ...Array.from(hosts()[0].querySelectorAll('*'))]) {
      for (const c of Array.from(e.classList)) {
        expect(/^(otz-|pi$|pi-|dialogo-confirmacao)/.test(c), `${e.tagName}.${c}`).toBe(true);
      }
      for (const a of Array.from(e.attributes)) {
        expect(/^(hlm|brn)/i.test(a.name), `${e.tagName}[${a.name}]`).toBe(false);
      }
    }
    expect(document.body.querySelector('ng-icon, hlm-spinner')).toBeNull();
  });

  it('a mensagem com quebra de linha vira dois parágrafos; só quebras não cria parágrafo vazio', () => {
    perguntar({ ...PERGUNTA, mensagem: 'Primeira parte.\nSegunda parte.' });
    const ps = Array.from(document.getElementById(dialogo().getAttribute('aria-describedby')!)!.querySelectorAll('p'));
    expect(ps.map(texto)).toEqual(['Primeira parte.', 'Segunda parte.']);
  });

  it('título e mensagem hostis (HTML, RTL, emoji, \\u0000) aparecem como texto', () => {
    const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸 \u0000 <b>negrito</b>';
    perguntar({ ...PERGUNTA, titulo: hostil, mensagem: hostil });
    const d = dialogo();
    expect(d.querySelector('img, b')).toBeNull();
    expect(texto(document.getElementById(d.getAttribute('aria-labelledby')!))).toContain('<img src=x onerror=alert(1)>');
    expect(texto(document.getElementById(d.getAttribute('aria-describedby')!))).toContain('مرحبا 🌸');
  });
});

describe('CA20.14 diálogo: respostas', () => {
  it('"Cancelar" emite false, completa, fecha e tira o host do document.body', () => {
    const r = perguntar();
    botao('nao').click();
    expect(r.respostas).toEqual([false]);
    expect(r.completo()).toBe(true);
    expect(close).toHaveBeenCalled();
    expect(hosts()).toHaveLength(0);
    expect(dialogos()).toHaveLength(0);
  });

  it('confirmar emite true, completa e tira o host do document.body', () => {
    const r = perguntar();
    botao('sim').click();
    expect(r.respostas).toEqual([true]);
    expect(r.completo()).toBe(true);
    expect(hosts()).toHaveLength(0);
  });

  it('Esc (evento cancel) emite false, impede o fechamento nativo e fecha pelo serviço', () => {
    const r = perguntar();
    const ev = esc();
    expect(ev.defaultPrevented).toBe(true);
    expect(r.respostas).toEqual([false]);
    expect(r.completo()).toBe(true);
    expect(hosts()).toHaveLength(0);
  });

  it('duplo clique no confirmar: uma resposta só', () => {
    const r = perguntar();
    const sim = botao('sim');
    sim.click();
    sim.click();
    expect(r.respostas).toEqual([true]);
  });

  it('confirmar e depois Esc no mesmo diálogo (já respondido): continua só o true', () => {
    const r = perguntar();
    const d = dialogo();
    const sim = botao('sim', d);
    sim.click();
    d.dispatchEvent(new Event('cancel', { cancelable: true }));
    botao('nao', d).click();
    expect(r.respostas).toEqual([true]);
  });

  it('clicar no fundo (no próprio <dialog>) não fecha nem responde', () => {
    const r = perguntar();
    const d = dialogo();
    d.dispatchEvent(new MouseEvent('click', { bubbles: true, clientX: 1, clientY: 1 }));
    d.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    d.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
    expect(r.respostas).toEqual([]);
    expect(r.completo()).toBe(false);
    expect(d.hasAttribute('open')).toBe(true);
    expect(close).not.toHaveBeenCalled();
    expect(hosts()).toHaveLength(1);
  });

  it('ao fechar (Cancelar, confirmar e Esc), o foco volta ao botão que abriu', () => {
    for (const responder of [() => botao('nao').click(), () => botao('sim').click(), () => esc()]) {
      abridor.focus();
      perguntar();
      expect(document.activeElement).not.toBe(abridor);
      responder();
      expect(document.activeElement).toBe(abridor);
    }
  });

  it('quem abriu saiu da página: fechar não quebra e não tenta focar o elemento solto', () => {
    const r = perguntar();
    abridor.remove();
    expect(() => botao('nao').click()).not.toThrow();
    expect(r.respostas).toEqual([false]);
    expect(hosts()).toHaveLength(0);
  });

  it('cancelar a inscrição com o diálogo aberto fecha o diálogo, tira o host e devolve o foco', () => {
    const r = perguntar();
    expect(hosts()).toHaveLength(1);
    r.sub.unsubscribe();
    expect(close).toHaveBeenCalledTimes(1);
    expect(hosts()).toHaveLength(0);
    expect(document.activeElement).toBe(abridor);
    expect(r.respostas).toEqual([]);
  });

  it('dois diálogos seguidos: ids diferentes, cada um com a própria resposta, nada fica no body', () => {
    const a = perguntar({ ...PERGUNTA, titulo: 'Primeiro' });
    const idA = dialogo().getAttribute('aria-labelledby');
    botao('nao').click();
    const b = perguntar({ ...PERGUNTA, titulo: 'Segundo' });
    const idB = dialogo().getAttribute('aria-labelledby');
    expect(idA).not.toBe(idB);
    expect(texto(document.getElementById(idB!))).toBe('Segundo');
    botao('sim').click();
    expect(a.respostas).toEqual([false]);
    expect(b.respostas).toEqual([true]);
    expect(hosts()).toHaveLength(0);
  });

  it('dois diálogos ao mesmo tempo: ids não se repetem e responder um não fecha o outro', () => {
    const a = perguntar({ ...PERGUNTA, titulo: 'Primeiro' });
    const b = perguntar({ ...PERGUNTA, titulo: 'Segundo' });
    const [da, db] = dialogos();
    const ids = [da, db].flatMap((d) => [d.getAttribute('aria-labelledby'), d.getAttribute('aria-describedby')]);
    expect(new Set(ids).size).toBe(4);
    botao('sim', db).click();
    expect(b.respostas).toEqual([true]);
    expect(a.respostas).toEqual([]);
    expect(hosts()).toHaveLength(1);
    expect(da.hasAttribute('open')).toBe(true);
  });
});

describe('CA20.14 diálogo: variante de perigo', () => {
  it('perigo: true usa otz-botao--perigo no confirmar; o cancelar nunca', () => {
    perguntar({ ...PERGUNTA, confirmar: 'Apagar dados', perigo: true });
    expect(botao('sim').classList.contains('otz-botao')).toBe(true);
    expect(botao('sim').classList.contains('otz-botao--perigo')).toBe(true);
    expect(botao('nao').classList.contains('otz-botao--perigo')).toBe(false);
  });

  for (const perigo of [undefined, false]) {
    it(`perigo ${String(perigo)}: o confirmar é otz-botao, sem a variante de perigo`, () => {
      perguntar({ ...PERGUNTA, perigo });
      expect(botao('sim').classList.contains('otz-botao')).toBe(true);
      expect(botao('sim').classList.contains('otz-botao--perigo')).toBe(false);
      expect(document.body.querySelector('.otz-botao--perigo')).toBeNull();
    });
  }
});
