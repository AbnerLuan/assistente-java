// QA da spec 21 (painel): JanelaModal (janela modal com conteúdo, usada em Conectar novo e no QR).
// CA21.14: abre com showModal(), role="dialog", aria-labelledby no título e aria-describedby na
// descrição; foco inicial no primeiro elemento focável do conteúdo; Esc (evento cancel) fecha com
// undefined; clicar no fundo não fecha; foco volta a quem abriu (ou à opção `origem`, lida no
// fechamento); cancelar a inscrição fecha e tira o host do body; duas janelas seguidas funcionam;
// margin: auto no CSS. Volta 1: Voltar/Avançar do navegador (Location/popstate) fecha com undefined.
// Ataques: fechar duas vezes, Esc depois de fechar, origem que sumiu, conteúdo sem focável, primeiro
// campo desabilitado, contexto hostil, conteúdo destruído (ngOnDestroy) ao fechar.
// CA21.22 (parte do comando): o script lint:css do package.json lista os .css da spec e eles só usam
// tokens. O jsdom não implementa showModal/close: os métodos são substituídos e restaurados.
import { Component, OnDestroy, inject } from '@angular/core';
import { Location } from '@angular/common';
import { SpyLocation, provideLocationMocks } from '@angular/common/testing';
import { TestBed } from '@angular/core/testing';
import { Subscription } from 'rxjs';
import { CONTEXTO_JANELA, JanelaModal, JanelaRef } from './janela-modal';

type Metodo = PropertyDescriptor | undefined;

let originalShowModal: Metodo;
let originalClose: Metodo;
let showModal: ReturnType<typeof vi.fn>;
let close: ReturnType<typeof vi.fn>;
let abridor: HTMLButtonElement;
let inscricoes: Subscription[];
let destruidos: number;

@Component({
  template: `
    <h2 id="janela-teste-titulo">Título da janela</h2>
    <p id="janela-teste-descricao">Descrição {{ contexto?.nome }}</p>
    <input id="janela-teste-campo" />
    <button type="button" data-ok (click)="ref.fechar('ok')">OK</button>
  `,
})
class Conteudo implements OnDestroy {
  readonly ref = inject<JanelaRef<string>>(JanelaRef);
  readonly contexto = inject(CONTEXTO_JANELA) as { nome: string } | undefined;
  ngOnDestroy(): void {
    destruidos++;
  }
}

@Component({
  template: `
    <h2 id="janela-sem-foco-titulo">Sem nada focável</h2>
    <p>Só texto.</p>
  `,
})
class SemFocavel {}

@Component({
  template: `
    <h2 id="janela-desabilitado-titulo">Primeiro desabilitado</h2>
    <input id="desabilitado" disabled />
    <select id="segundo"><option>a</option></select>
  `,
})
class PrimeiroDesabilitado {}

function dialogos(): HTMLDialogElement[] {
  return Array.from(document.body.querySelectorAll<HTMLDialogElement>('dialog'));
}

function hosts(): Element[] {
  return Array.from(document.body.querySelectorAll('app-janela-modal'));
}

function dialogo(): HTMLDialogElement {
  const d = dialogos().at(-1);
  if (!d) throw new Error('nenhuma janela aberta');
  return d;
}

interface Aberta {
  resultados: (string | undefined)[];
  completo: () => boolean;
  sub: Subscription;
}

function abrir(
  componente: unknown = Conteudo,
  opcoes: Record<string, unknown> = { idTitulo: 'janela-teste-titulo', idDescricao: 'janela-teste-descricao' },
): Aberta {
  const resultados: (string | undefined)[] = [];
  let terminou = false;
  const sub = TestBed.inject(JanelaModal)
    .abrir<string>(componente as never, opcoes as never)
    .subscribe({ next: (v) => resultados.push(v), complete: () => (terminou = true) });
  inscricoes.push(sub);
  return { resultados, completo: () => terminou, sub };
}

function esc(d: HTMLDialogElement = dialogo()): Event {
  const ev = new Event('cancel', { cancelable: true });
  d.dispatchEvent(ev);
  return ev;
}

beforeEach(() => {
  inscricoes = [];
  destruidos = 0;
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
  TestBed.configureTestingModule({ providers: [provideLocationMocks()] });
  abridor = document.createElement('button');
  abridor.type = 'button';
  abridor.textContent = 'Conectar novo';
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

describe('CA21.14 JanelaModal: abertura e acessibilidade', () => {
  it('test_ca21_14_abre_com_showmodal_role_dialog_e_ids: role="dialog", título e descrição ligados', () => {
    abrir();
    expect(showModal).toHaveBeenCalledTimes(1);
    const d = dialogo();
    expect(d.hasAttribute('open')).toBe(true);
    expect(d.getAttribute('role')).toBe('dialog');
    const titulo = document.getElementById(d.getAttribute('aria-labelledby')!);
    const descricao = document.getElementById(d.getAttribute('aria-describedby')!);
    expect(titulo?.textContent?.trim()).toBe('Título da janela');
    expect(d.contains(titulo)).toBe(true);
    expect(d.contains(descricao)).toBe(true);
    // Um host só, anexado ao body, com o conteúdo projetado dentro do <dialog>
    expect(hosts().length).toBe(1);
    expect(d.querySelector('#janela-teste-campo')).not.toBeNull();
  });

  it('sem idDescricao, o <dialog> não tem aria-describedby (nada apontando para id inexistente)', () => {
    abrir(Conteudo, { idTitulo: 'janela-teste-titulo' });
    expect(dialogo().hasAttribute('aria-describedby')).toBe(false);
  });

  it('test_ca21_14_foco_inicial_no_primeiro_focavel: o primeiro campo do conteúdo recebe o foco', () => {
    abrir();
    expect(document.activeElement).toBe(document.getElementById('janela-teste-campo'));
  });

  it('primeiro campo desabilitado: o foco vai para o próximo focável', () => {
    abrir(PrimeiroDesabilitado, { idTitulo: 'janela-desabilitado-titulo' });
    expect(document.activeElement).toBe(document.getElementById('segundo'));
  });

  it('conteúdo sem nada focável: abre sem erro', () => {
    expect(() => abrir(SemFocavel, { idTitulo: 'janela-sem-foco-titulo' })).not.toThrow();
    expect(dialogo().hasAttribute('open')).toBe(true);
  });

  it('o contexto chega ao conteúdo; contexto hostil vira texto', () => {
    abrir(Conteudo, {
      idTitulo: 'janela-teste-titulo',
      idDescricao: 'janela-teste-descricao',
      contexto: { nome: '<img src=x onerror=alert(1)> مرحبا 🌸' },
    });
    const descricao = document.getElementById('janela-teste-descricao')!;
    expect(descricao.textContent).toContain('<img src=x onerror=alert(1)> مرحبا 🌸');
    expect(descricao.querySelector('img')).toBeNull();
  });

  it('só classes otz-, pi ou o prefixo janela-modal no host e no <dialog> (CA21.1)', () => {
    abrir();
    const host = hosts()[0];
    for (const e of [host, dialogo()]) {
      for (const c of Array.from(e.classList)) expect(/^(otz-|pi$|pi-|janela-modal)/.test(c), `${e.tagName}.${c}`).toBe(true);
      for (const a of Array.from(e.attributes)) expect(/^(hlm|brn)/i.test(a.name), a.name).toBe(false);
    }
  });
});

describe('CA21.14 JanelaModal: fechamento', () => {
  it('test_ca21_14_esc_fecha_com_undefined: o cancel é impedido, devolve undefined, completa e tira o host', () => {
    const a = abrir();
    const ev = esc();
    expect(ev.defaultPrevented).toBe(true);
    expect(a.resultados).toEqual([undefined]);
    expect(a.completo()).toBe(true);
    expect(close).toHaveBeenCalled();
    expect(hosts()).toEqual([]);
    expect(dialogos()).toEqual([]);
    expect(destruidos).toBe(1);
  });

  it('test_ca21_14_clique_no_fundo_nao_fecha: clique no próprio <dialog> (o fundo) não fecha', () => {
    const a = abrir();
    const d = dialogo();
    d.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    d.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    expect(a.resultados).toEqual([]);
    expect(d.hasAttribute('open')).toBe(true);
    expect(hosts().length).toBe(1);
  });

  it('o conteúdo fecha com resultado; um segundo fechar e um Esc depois não emitem de novo', () => {
    const a = abrir();
    const ok = dialogo().querySelector<HTMLButtonElement>('button[data-ok]')!;
    ok.click();
    ok.click();
    expect(a.resultados).toEqual(['ok']);
    expect(a.completo()).toBe(true);
    expect(hosts()).toEqual([]);
  });

  it('test_ca21_14_foco_volta_a_quem_abriu: ao fechar por Esc, o foco volta ao botão que abriu', () => {
    abrir();
    expect(document.activeElement).not.toBe(abridor);
    esc();
    expect(document.activeElement).toBe(abridor);
  });

  it('opção origem (elemento): o foco volta para ela, não para quem estava focado na abertura', () => {
    const outro = document.createElement('button');
    outro.textContent = 'Reconectar Ana';
    document.body.appendChild(outro);
    abrir(Conteudo, { idTitulo: 'janela-teste-titulo', origem: outro });
    esc();
    expect(document.activeElement).toBe(outro);
    outro.remove();
  });

  it('opção origem (função): é lida só no fechamento (o botão foi trocado depois da abertura)', () => {
    let atual: HTMLButtonElement | null = null;
    const origem = vi.fn(() => atual);
    abrir(Conteudo, { idTitulo: 'janela-teste-titulo', origem });
    expect(origem).not.toHaveBeenCalled();
    atual = document.createElement('button');
    document.body.appendChild(atual);
    esc();
    expect(origem).toHaveBeenCalled();
    expect(document.activeElement).toBe(atual);
    atual.remove();
  });

  it('origem que saiu da página (ou função que devolve null): fecha sem erro e não foca nada solto', () => {
    const solta = document.createElement('button');
    abrir(Conteudo, { idTitulo: 'janela-teste-titulo', origem: solta });
    expect(() => esc()).not.toThrow();
    expect(document.activeElement).not.toBe(solta);
    abrir(Conteudo, { idTitulo: 'janela-teste-titulo', origem: () => null });
    expect(() => esc()).not.toThrow();
    expect(hosts()).toEqual([]);
  });

  it('quem abriu sumiu da página antes de fechar: fecha sem erro', () => {
    abrir();
    abridor.remove();
    expect(() => esc()).not.toThrow();
    expect(hosts()).toEqual([]);
  });

  it('test_ca21_14_unsubscribe_fecha_e_tira_host: cancelar a inscrição fecha, destrói o conteúdo e tira o host', () => {
    const a = abrir();
    a.sub.unsubscribe();
    expect(close).toHaveBeenCalled();
    expect(hosts()).toEqual([]);
    expect(destruidos).toBe(1);
    expect(a.resultados).toEqual([]);
    expect(document.activeElement).toBe(abridor);
  });

  it('test_ca21_14_duas_seguidas: abrir, fechar e abrir de novo funciona, sem resto da primeira', () => {
    const a = abrir();
    esc();
    const b = abrir();
    expect(hosts().length).toBe(1);
    expect(showModal).toHaveBeenCalledTimes(2);
    expect(document.activeElement).toBe(document.getElementById('janela-teste-campo'));
    dialogo().querySelector<HTMLButtonElement>('button[data-ok]')!.click();
    expect(a.resultados).toEqual([undefined]);
    expect(b.resultados).toEqual(['ok']);
    expect(hosts()).toEqual([]);
  });

  it('a segunda aberta de dentro do resultado da primeira (QR depois do Conectar novo) fica com o foco', () => {
    let segunda: Aberta | null = null;
    const resultados: (string | undefined)[] = [];
    inscricoes.push(
      TestBed.inject(JanelaModal)
        .abrir<string>(Conteudo, { idTitulo: 'janela-teste-titulo' })
        .subscribe((r) => {
          resultados.push(r);
          segunda = abrir();
        }),
    );
    dialogo().querySelector<HTMLButtonElement>('button[data-ok]')!.click();
    expect(resultados).toEqual(['ok']);
    expect(segunda).not.toBeNull();
    expect(hosts().length).toBe(1);
    // O foco devolvido ao abridor da primeira não rouba o foco da nova
    expect(document.activeElement).toBe(document.getElementById('janela-teste-campo'));
  });
});

describe('Volta 1: navegação do navegador fecha a janela', () => {
  it('test_ca21_14_popstate_fecha_com_undefined: Voltar (Location) fecha devolvendo undefined e tira o host', () => {
    const a = abrir();
    (TestBed.inject(Location) as SpyLocation).simulateUrlPop('/outra');
    expect(a.resultados).toEqual([undefined]);
    expect(a.completo()).toBe(true);
    expect(hosts()).toEqual([]);
    expect(destruidos).toBe(1);
  });

  it('depois de fechada, uma navegação seguinte não emite nada nem quebra', () => {
    const a = abrir();
    esc();
    (TestBed.inject(Location) as SpyLocation).simulateUrlPop('/outra');
    expect(a.resultados).toEqual([undefined]);
  });

  it('com duas janelas abertas em sequência, a navegação só fecha a que está aberta', () => {
    const a = abrir();
    esc();
    const b = abrir();
    (TestBed.inject(Location) as SpyLocation).simulateUrlPop('/x');
    expect(a.resultados).toEqual([undefined]);
    expect(b.resultados).toEqual([undefined]);
    expect(hosts()).toEqual([]);
  });
});

// Lido do disco em tempo de execução (vitest roda em Node), como o fase5-sem-material.spec.ts.
async function ler(relativo: string): Promise<string> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as {
    readFileSync(p: string, enc: string): string;
    existsSync(p: string): boolean;
  };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const achado = [path.resolve(cwd, relativo), path.resolve(cwd, 'frontend', relativo)].find((c) => fs.existsSync(c));
  if (!achado) throw new Error(`${relativo} não encontrado a partir de ${cwd}`);
  return fs.readFileSync(achado, 'utf8');
}

describe('CA21.14 / CA21.22 CSS', () => {
  it('test_ca21_14_margin_auto: o .janela-modal tem margin: auto e o fundo usa --otz-color-bg-mask', async () => {
    const css = (await ler('src/app/atendimento/dialogo/janela-modal.css')).replace(/\/\*[\s\S]*?\*\//g, '');
    const regra = /\.janela-modal\s*\{([^}]*)\}/.exec(css)?.[1] ?? '';
    expect(regra).toMatch(/margin:\s*auto/);
    const fundo = /\.janela-modal::backdrop\s*\{([^}]*)\}/.exec(css)?.[1] ?? '';
    expect(fundo).toMatch(/var\(--otz-color-bg-mask\)/);
  });

  it('test_ca21_22_lint_css_cobre_os_css_da_spec: o script lista sombra, aguardando, numeros e dialogo', async () => {
    const pkg = JSON.parse(await ler('package.json')) as { scripts: Record<string, string> };
    const script = pkg.scripts['lint:css'];
    expect(script).toContain('src/app/atendimento/sombra.page.css');
    expect(script).toContain('src/app/atendimento/aguardando.page.css');
    expect(script).toContain('src/app/numeros/**/*.css');
    expect(script).toContain('src/app/atendimento/dialogo/**/*.css');
  });

  for (const arquivo of [
    'src/app/atendimento/dialogo/janela-modal.css',
    'src/app/atendimento/sombra.page.css',
    'src/app/atendimento/aguardando.page.css',
    'src/app/numeros/numeros.page.css',
    'src/app/numeros/novo-numero.dialog.css',
    'src/app/numeros/qr.dialog.css',
  ]) {
    it(`${arquivo}: só tokens (sem hex, rgb, --otz-p-* nem px fora de media query)`, async () => {
      const css = (await ler(arquivo)).replace(/\/\*[\s\S]*?\*\//g, '');
      expect(css).not.toMatch(/#[0-9a-f]{3,8}\b/i);
      expect(css).not.toMatch(/\brgba?\(|\bhsla?\(/i);
      expect(css).not.toMatch(/--otz-p-/);
      // Remove os blocos @media inteiros (com as chaves aninhadas): px lá dentro vale (Spec 38 usa 1px no cabeçalho
      // escondido dos cartões)
      let semMedia = css;
      for (let i = semMedia.indexOf('@media'); i >= 0; i = semMedia.indexOf('@media')) {
        const abre = semMedia.indexOf('{', i);
        let nivel = 0;
        let fim = abre;
        for (; fim < semMedia.length; fim++) {
          if (semMedia[fim] === '{') nivel++;
          else if (semMedia[fim] === '}' && --nivel === 0) break;
        }
        semMedia = semMedia.slice(0, i) + semMedia.slice(fim + 1);
      }
      expect(semMedia).not.toMatch(/\d+px/);
    });
  }
});
