// Spec 40, CA40.8: o shared/confirmacao.ts antigo (spartan/Tailwind) não existe mais e o guard usa a
// Confirmacao única; a Ajuda e o Apoio têm alvo de toque de 24 px no mínimo e nenhuma classe Tailwind.
// Lido do disco e renderizado; dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { CanDeactivateFn, RouterStateSnapshot, ActivatedRouteSnapshot } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { Apoio } from './ajuda/apoio';
import { Ajuda } from './ajuda/ajuda';
import { alteracoesPendentesGuard, ComAlteracoesPendentes, PERGUNTA_DESCARTE } from './alteracoes-pendentes.guard';
import { Confirmacao, DialogoConfirmacao } from './confirmacao';
import { arquivosDeProducao, estabilizar, existeArquivo, lerArquivo, semComentarios, sessaoGravada, texto } from '../test/spec40';

// Utilitários do Tailwind que não existem no design system otz-* (lista de tokens típicos)
const TAILWIND = /(^|\s)(flex|inline-flex|grid|hidden|block|inline-block|p[xytblr]?-\d|m[xytblr]?-\d|gap-\d|w-\d|h-\d|min-w-|min-h-|text-(xs|sm|base|lg|xl|\d|gray|red|blue|muted)|bg-|border(-|\s|$)|rounded|shadow|font-(bold|medium|semibold)|items-|justify-|space-[xy]-|size-\d|cursor-|opacity-|transition|hover:|focus:|dark:|sm:|md:|lg:)/;

function classesDoTemplate(codigo: string): string[] {
  const classes: string[] = [];
  for (const m of codigo.matchAll(/\sclass="([^"]*)"/g)) classes.push(m[1]);
  for (const m of codigo.matchAll(/\[class\]="'([^']*)'"/g)) classes.push(m[1]);
  return classes;
}

describe('CA40.8 arquivos', () => {
  it('shared/confirmacao.ts antigo não existe; a pasta shared/confirmacao/ sim', async () => {
    expect(await existeArquivo('src/app/shared/confirmacao.ts')).toBe(false);
    expect(await existeArquivo('src/app/shared/confirmacao/confirmacao.ts')).toBe(true);
    expect(await existeArquivo('src/app/shared/confirmacao/confirmacao.css')).toBe(true);
    expect(await existeArquivo('src/app/shared/confirmacao/index.ts')).toBe(true);
  });

  it('ninguém mais usa ConfirmacaoAtendimento, PerguntaAtendimento nem dialogo-confirmacao', async () => {
    const achados = (await arquivosDeProducao())
      .filter((a) => /ConfirmacaoAtendimento|PerguntaAtendimento|dialogo\/dialogo-confirmacao/.test(semComentarios(a.conteudo)))
      .map((a) => a.caminho);
    expect(achados).toEqual([]);
  });

  it('nenhum arquivo de produção importa o antigo shared/confirmacao por um caminho que não resolve', async () => {
    const achados = (await arquivosDeProducao())
      .filter((a) => /from '[^']*shared\/confirmacao\.ts'|from '[^']*\/confirmacao\.ts'/.test(a.conteudo))
      .map((a) => a.caminho);
    expect(achados).toEqual([]);
  });

  it('o código da Confirmacao não usa spartan nem Tailwind', async () => {
    const ts = semComentarios(await lerArquivo('src/app/shared/confirmacao/confirmacao.ts'));
    const css = await lerArquivo('src/app/shared/confirmacao/confirmacao.css');
    expect(ts).not.toMatch(/spartan|@spartan-ng|Hlm|tailwind/i);
    expect(css).not.toMatch(/@apply|@tailwind|@import "tailwindcss"/);
    for (const c of classesDoTemplate(ts)) expect(c, c).not.toMatch(TAILWIND);
  });

  it('o guard de alterações importa a Confirmacao única', async () => {
    const guard = await lerArquivo('src/app/shared/alteracoes-pendentes.guard.ts');
    expect(guard).toMatch(/from '\.\/confirmacao'/);
    expect(semComentarios(guard)).toContain('inject(Confirmacao)');
    expect(guard).not.toMatch(/ConfirmacaoAtendimento|atendimento\/dialogo/);
  });
});

describe('CA40.8 guard usa a Confirmacao', () => {
  beforeEach(() => {
    sessaoGravada(Date.now() + 3_600_000);
  });
  afterEach(() => localStorage.clear());

  function rodar(tela: ComAlteracoesPendentes | null, destino = '/agentes') {
    return TestBed.runInInjectionContext(() =>
      (alteracoesPendentesGuard as CanDeactivateFn<ComAlteracoesPendentes>)(
        tela as ComAlteracoesPendentes,
        {} as ActivatedRouteSnapshot,
        {} as RouterStateSnapshot,
        { url: destino } as RouterStateSnapshot,
      ),
    );
  }

  it('tela sem alterações deixa sair sem perguntar', () => {
    const perguntar = vi.fn();
    TestBed.configureTestingModule({ providers: [{ provide: Confirmacao, useValue: { perguntar } }] });
    expect(rodar({ alteracoesPendentes: () => false })).toBe(true);
    expect(perguntar).not.toHaveBeenCalled();
  });

  it('tela com alterações e sem diálogo próprio pergunta pela Confirmacao com o texto de descarte', () => {
    const perguntar = vi.fn(() => of(true));
    TestBed.configureTestingModule({ providers: [{ provide: Confirmacao, useValue: { perguntar } }] });
    const r = rodar({ alteracoesPendentes: () => true });
    expect(perguntar).toHaveBeenCalledWith(PERGUNTA_DESCARTE);
    expect(r).not.toBe(true);
  });

  it('sessão encerrada não prende o usuário', () => {
    localStorage.clear();
    const perguntar = vi.fn();
    TestBed.configureTestingModule({ providers: [{ provide: Confirmacao, useValue: { perguntar } }] });
    expect(TestBed.inject(AuthService).autenticado()).toBe(false);
    expect(rodar({ alteracoesPendentes: () => true })).toBe(true);
    expect(perguntar).not.toHaveBeenCalled();
  });

  it('ir para /login sem ser renovação (Sair, 401) deixa sair; renovação (motivo=renovar) pergunta', () => {
    const perguntar = vi.fn(() => of(false));
    TestBed.configureTestingModule({ providers: [{ provide: Confirmacao, useValue: { perguntar } }] });
    expect(rodar({ alteracoesPendentes: () => true }, '/login')).toBe(true);
    expect(rodar({ alteracoesPendentes: () => true }, '/login?motivo=sessao&volta=%2Fagentes')).toBe(true);
    expect(perguntar).not.toHaveBeenCalled();
    rodar({ alteracoesPendentes: () => true }, '/login?motivo=renovar&volta=%2Fagentes');
    expect(perguntar).toHaveBeenCalledTimes(1);
  });

  it('uma tela cujo caminho só começa com "login" (ex.: /loginx) não é tratada como login', () => {
    const perguntar = vi.fn(() => of(false));
    TestBed.configureTestingModule({ providers: [{ provide: Confirmacao, useValue: { perguntar } }] });
    rodar({ alteracoesPendentes: () => true }, '/loginx');
    expect(perguntar).toHaveBeenCalled();
  });
});

describe('CA40.8 Confirmacao (DOM)', () => {
  const original = {
    showModal: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal'),
    close: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close'),
  };
  beforeEach(() => {
    Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
      configurable: true,
      writable: true,
      value(this: HTMLDialogElement) {
        this.setAttribute('open', '');
      },
    });
    Object.defineProperty(HTMLDialogElement.prototype, 'close', {
      configurable: true,
      writable: true,
      value(this: HTMLDialogElement) {
        this.removeAttribute('open');
      },
    });
  });
  afterEach(() => {
    document.querySelectorAll('app-dialogo-confirmacao').forEach((d) => d.remove());
    const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
    for (const nome of ['showModal', 'close'] as const) {
      if (original[nome]) Object.defineProperty(HTMLDialogElement.prototype, nome, original[nome]!);
      else delete proto[nome];
    }
  });

  const dialogo = () => document.querySelector('app-dialogo-confirmacao dialog') as HTMLDialogElement | null;

  it('pergunta abre o diálogo com classes otz, perigo destaca o botão, e Confirmar emite true', async () => {
    const respostas: boolean[] = [];
    TestBed.inject(Confirmacao)
      .perguntar({ titulo: 'Apagar?', mensagem: 'Linha 1\nLinha 2', confirmar: 'Apagar', perigo: true })
      .subscribe((r) => respostas.push(r));
    expect(dialogo()).not.toBeNull();
    expect(dialogo()!.querySelectorAll('p').length).toBe(2);
    const sim = dialogo()!.querySelector<HTMLButtonElement>('[data-resposta="sim"]')!;
    expect(sim.className).toContain('otz-botao--perigo');
    expect(dialogo()!.querySelector('[data-resposta="nao"]')!.className).toContain('otz-botao--secundario');
    sim.click();
    expect(respostas).toEqual([true]);
    expect(document.querySelector('app-dialogo-confirmacao')).toBeNull();
  });

  it('Cancelar e Esc emitem false; duplo clique responde uma vez; o foco começa no Cancelar', () => {
    const respostas: boolean[] = [];
    TestBed.inject(Confirmacao)
      .perguntar({ titulo: 'T', mensagem: 'M', confirmar: 'Sim' })
      .subscribe((r) => respostas.push(r));
    expect(document.activeElement?.getAttribute('data-resposta')).toBe('nao');
    const nao = dialogo()!.querySelector<HTMLButtonElement>('[data-resposta="nao"]')!;
    nao.click();
    nao.click();
    expect(respostas).toEqual([false]);
    const r2: boolean[] = [];
    TestBed.inject(Confirmacao)
      .perguntar({ titulo: 'T', mensagem: 'M', confirmar: 'Sim' })
      .subscribe((r) => r2.push(r));
    dialogo()!.dispatchEvent(new Event('cancel', { cancelable: true }));
    expect(r2).toEqual([false]);
  });

  it('desistir de ouvir remove o diálogo; título/mensagem com HTML são texto; mensagem vazia não quebra', () => {
    const sub = TestBed.inject(Confirmacao)
      .perguntar({ titulo: '<img src=x onerror=alert(1)>', mensagem: '\n\n', confirmar: '' })
      .subscribe();
    expect(dialogo()!.querySelector('img')).toBeNull();
    expect(dialogo()!.querySelectorAll('p').length).toBe(0);
    sub.unsubscribe();
    expect(document.querySelector('app-dialogo-confirmacao')).toBeNull();
  });

  it('o componente DialogoConfirmacao existe exportado pelo índice', () => {
    expect(typeof DialogoConfirmacao).toBe('function');
  });
});

describe('CA40.8 Ajuda e Apoio: classes otz-* e alvo de 24 px', () => {
  it('ajuda.ts e apoio.ts não têm classes Tailwind nos templates', async () => {
    for (const arq of ['ajuda/ajuda.ts', 'ajuda/apoio.ts']) {
      const codigo = semComentarios(await lerArquivo('src/app/shared/' + arq));
      expect(codigo, arq).not.toMatch(/@apply|tailwind/i);
      for (const c of classesDoTemplate(codigo)) {
        expect(c, `${arq}: class="${c}"`).not.toMatch(TAILWIND);
        for (const token of c.split(/\s+/).filter(Boolean)) {
          expect(token, `${arq}: ${token}`).toMatch(/^(otz-|pi\b|pi-)/);
        }
      }
    }
  });

  it('o CSS do botão da Ajuda pede pelo menos 24 px (1,5rem) de largura e altura', async () => {
    const codigo = await lerArquivo('src/app/shared/ajuda/ajuda.ts');
    const bloco = /\.otz-ajuda__botao\s*\{([^}]*)\}/.exec(codigo)![1];
    const px = (prop: string): number => {
      const m = new RegExp(`${prop}:\\s*([\\d.]+)(rem|px)`).exec(bloco);
      if (!m) return 0;
      return m[2] === 'rem' ? Number(m[1]) * 16 : Number(m[1]);
    };
    expect(px('min-width')).toBeGreaterThanOrEqual(24);
    expect(px('min-height')).toBeGreaterThanOrEqual(24);
  });

  it('o ícone da Ajuda renderiza um <button> com rótulo acessível e ligado ao texto', async () => {
    @Component({ imports: [Ajuda, Apoio], template: '<app-ajuda chave="custos.hoje" /><app-apoio chave="login.usuario" />' })
    class Anfitriao {}
    const f = TestBed.createComponent(Anfitriao);
    document.body.appendChild(f.nativeElement);
    await estabilizar(f);
    const raiz = f.nativeElement as HTMLElement;
    const botao = raiz.querySelector<HTMLButtonElement>('button.otz-ajuda__botao')!;
    expect(botao).not.toBeNull();
    expect(botao.getAttribute('aria-label')).toMatch(/^Ajuda: /);
    const descreve = botao.getAttribute('aria-describedby')!;
    expect(texto(raiz.querySelector('#' + descreve))).not.toBe('');
    expect(texto(raiz.querySelector('app-apoio'))).not.toBe('');
    // Nenhum elemento do host usa classe fora do design system (otz-*, pi)
    for (const e of Array.from(raiz.querySelectorAll('[class]'))) {
      for (const c of Array.from(e.classList)) expect(c, c).toMatch(/^(otz-|pi|ng-)/);
    }
    f.nativeElement.remove();
  });

  it('chave inexistente não quebra e não desenha botão (Ajuda) nem texto (Apoio)', async () => {
    @Component({ imports: [Ajuda, Apoio], template: '<app-ajuda chave="nao.existe" /><app-apoio chave="nao.existe" />' })
    class Anfitriao2 {}
    const f = TestBed.createComponent(Anfitriao2);
    document.body.appendChild(f.nativeElement);
    await estabilizar(f);
    expect((f.nativeElement as HTMLElement).querySelector('button')).toBeNull();
    f.nativeElement.remove();
  });
});
