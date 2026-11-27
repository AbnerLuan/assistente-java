// Spec 11: ajuda na tela (catálogo, app-ajuda, app-apoio, app-como-funciona, tooltip).
// Ataque: CA11.1 (catálogo x fontes, lidos do disco), CA11.2 (textos vazios, longos, com "!",
// jargão de código, frases coladas pela concatenação), CA11.3 (hover, Tab, toque, Esc, blur,
// segundo toque, aria-describedby fixo, nome acessível sem leitura dupla, toque que não vira clique),
// CA11.5 (fechado por padrão, teclado, lembra por bloco, localStorage que lança), CA11.6 (trocar a
// constante muda o texto), CA11.9 (perfil), tooltip perto da borda e em 360px, vários por Tab, rota
// trocada com o tooltip aberto, prefers-reduced-motion, e as âncoras do "Ver na documentação".
import { ApplicationRef, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ATRASO_TOOLTIP_MS, CLASSES_TOOLTIP } from '@spartan-ng/helm/tooltip';
import { PerfilInstalacao, Status } from '../../core/api';
import { INTERVALO_STATUS_MS, StatusService } from '../../core/status.service';
import {
  INTERVALO_ATENDIMENTO_MS,
  PADROES_ATENDIMENTO,
  REGRAS_ATENDIMENTO,
} from '../../atendimento/atendimento.service';
import { JANELA_MEMORIA } from '../../conversas/conversas.service';
import { PRAZO_SERVICO } from '../../servicos/servicos.service';
import { DocsPage } from '../../docs/docs.page';
import { Ajuda } from './ajuda';
import { Apoio } from './apoio';
import { ComoFunciona } from './como-funciona';
import {
  EntradaAjuda,
  FRASES_COMO_FUNCIONA,
  LIMITE_APOIO,
  LIMITE_DICA,
  LIMITE_FRASE,
  TEXTOS,
  ancoraDoTitulo,
  duracao,
  entradaAjuda,
  textoDe,
} from './textos';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const CHAVES = Object.keys(TEXTOS) as (keyof typeof TEXTOS)[];
const ENTRADAS = TEXTOS as unknown as Record<string, EntradaAjuda>;

// ------------------------------------------------------------------------------------------
// Fontes do disco (vitest roda em Node)

interface Fs {
  readFileSync(p: string, enc: string): string;
  existsSync(p: string): boolean;
  readdirSync(p: string, o: { withFileTypes: true }): { name: string; isDirectory(): boolean }[];
}
interface Path {
  resolve(...p: string[]): string;
  join(...p: string[]): string;
  relative(a: string, b: string): string;
}

let fsCache: { fs: Fs; path: Path; raiz: string } | null = null;

async function disco(): Promise<{ fs: Fs; path: Path; raiz: string }> {
  if (fsCache) return fsCache;
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as Fs;
  const path = (await import(/* @vite-ignore */ modPath)) as Path;
  const proc = (globalThis as unknown as { process: { cwd(): string } }).process;
  const candidatos = [path.resolve(proc.cwd()), path.resolve(proc.cwd(), 'frontend'), path.resolve(proc.cwd(), '..')];
  const raiz = candidatos.find((c) => fs.existsSync(path.join(c, 'src', 'app', 'shared', 'ajuda', 'textos.ts')));
  if (!raiz) throw new Error('frontend/ não encontrado a partir de ' + proc.cwd());
  fsCache = { fs, path, raiz };
  return fsCache;
}

async function fontesDoApp(): Promise<Map<string, string>> {
  const { fs, path, raiz } = await disco();
  const saida = new Map<string, string>();
  const andar = (dir: string) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const p = path.join(dir, e.name);
      if (e.isDirectory()) andar(p);
      else if (e.name.endsWith('.ts') && !e.name.endsWith('.spec.ts')) {
        saida.set(path.relative(raiz, p).replace(/\\/g, '/'), fs.readFileSync(p, 'utf8'));
      }
    }
  };
  andar(path.join(raiz, 'src', 'app'));
  return saida;
}

async function lerDoRepo(...partes: string[]): Promise<string> {
  const { fs, path, raiz } = await disco();
  return fs.readFileSync(path.join(raiz, ...partes), 'utf8');
}

// ------------------------------------------------------------------------------------------
// Textos do catálogo

interface TextoCatalogo {
  chave: string;
  onde: string;
  nivel: EntradaAjuda['nivel'];
  texto: string;
  limite: number;
}

function textos(): TextoCatalogo[] {
  const saida: TextoCatalogo[] = [];
  for (const chave of CHAVES) {
    const e = ENTRADAS[chave];
    if (e.nivel === 'dica') {
      saida.push({ chave, onde: 'texto', nivel: e.nivel, texto: textoDe(e.texto), limite: LIMITE_DICA });
      saida.push({ chave, onde: 'rotulo', nivel: e.nivel, texto: e.rotulo, limite: LIMITE_DICA });
    } else if (e.nivel === 'apoio') {
      saida.push({ chave, onde: 'texto', nivel: e.nivel, texto: textoDe(e.texto), limite: LIMITE_APOIO });
    } else {
      saida.push({ chave, onde: 'titulo', nivel: e.nivel, texto: e.titulo, limite: LIMITE_FRASE });
      (e.frases ?? []).forEach((f, i) =>
        saida.push({ chave, onde: `frase ${i}`, nivel: e.nivel, texto: textoDe(f), limite: LIMITE_FRASE }),
      );
      if (e.tabela) {
        e.tabela.colunas.forEach((c, i) =>
          saida.push({ chave, onde: `coluna ${i}`, nivel: e.nivel, texto: c, limite: LIMITE_FRASE }),
        );
        e.tabela.linhas.forEach(([r, t], i) => {
          saida.push({ chave, onde: `linha ${i} rótulo`, nivel: e.nivel, texto: r, limite: LIMITE_FRASE });
          saida.push({ chave, onde: `linha ${i}`, nivel: e.nivel, texto: textoDe(t), limite: LIMITE_FRASE });
        });
      }
    }
  }
  return saida;
}

// ------------------------------------------------------------------------------------------
// Componentes de teste

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

function status(perfil: PerfilInstalacao | null): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    ...(perfil ? { perfil } : {}),
  };
}

@Component({
  selector: 'qa-host-1',
  imports: [Ajuda],
  template: `
    <label for="campo">Modelo</label>
    <app-ajuda chave="agentes.modelo" />
    <input id="campo" />
  `,
})
class HostDica {}

@Component({
  selector: 'qa-host-2',
  imports: [Ajuda],
  template: `
    <app-ajuda chave="agentes.modelo" />
    <app-ajuda chave="servicos.url" />
    <app-ajuda chave="custos.hoje" />
  `,
})
class HostTres {}

@Component({
  selector: 'qa-host-3',
  imports: [Ajuda], template: `<app-ajuda chave="atendimento.estado.ia" [comRotulo]="true" />` })
class HostComRotulo {}

@Component({
  selector: 'qa-host-4',
  imports: [Ajuda], template: `<app-ajuda [chave]="chave()" />` })
class HostDinamico {
  readonly chave = signal('agentes.modelo');
}

@Component({
  selector: 'qa-host-5',
  imports: [ComoFunciona],
  template: `
    <app-como-funciona chave="atendimento.config.modos" />
    <app-como-funciona chave="atendimento.config.paraEVolta" />
  `,
})
class HostComoFunciona {}

@Component({
  selector: 'qa-host-6',
  imports: [ComoFunciona], template: `<app-como-funciona [chave]="chave()" />` })
class HostComoFuncionaDinamico {
  readonly chave = signal('numeros.pareamento');
}

@Component({
  selector: 'qa-host-7',
  imports: [Apoio, ComoFunciona, Ajuda],
  template: `
    <app-apoio id="a1" chave="conversas.limite" />
    <app-como-funciona chave="conversas.memoria" />
    <app-como-funciona chave="conversas.usoLimite" />
    <app-apoio id="a2" chave="numeros.apelido" />
    <app-ajuda chave="agentes.modelo" />
  `,
})
class HostPerfil {}

@Component({ selector: 'qa-outra', template: 'outra tela' })
class OutraTela {}

let falso: StatusFalso;

function configurar(extra: unknown[] = []): void {
  localStorage.clear();
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideSpartanHlm(),
      provideRouter([
        { path: 'docs', component: OutraTela },
        { path: 'outra', component: OutraTela },
        { path: 'tela', component: HostTres },
        { path: '', component: HostDica },
      ]),
      { provide: StatusService, useValue: falso },
      ...(extra as never[]),
    ],
  });
}

async function bombear(f?: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    f?.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  f?.detectChanges();
}

async function esperar(ms: number, f?: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r, ms));
  await bombear(f);
}

// Passou o atraso de abertura (300 ms), com folga.
const DEPOIS_DO_ATRASO = ATRASO_TOOLTIP_MS + 120;

function tooltipsAbertos(): HTMLElement[] {
  return Array.from(document.querySelectorAll<HTMLElement>('[role="tooltip"]')).filter((t) =>
    ['open', 'instant-open'].includes(t.getAttribute('data-state') ?? ''),
  );
}

function involucro(raiz: Element, i = 0): HTMLElement {
  return raiz.querySelectorAll<HTMLElement>('app-ajuda > span.otz-ajuda__involucro')[i];
}

function botao(raiz: Element, i = 0): HTMLButtonElement {
  return raiz.querySelectorAll<HTMLButtonElement>('app-ajuda button')[i];
}

function ponteiro(tipo: string, pointerType: string): Event {
  const Ctor = (globalThis as Qualquer).PointerEvent ?? MouseEvent;
  const e = new Ctor(tipo, { bubbles: tipo !== 'pointerenter' && tipo !== 'pointerleave', cancelable: true });
  if (e.pointerType !== pointerType) Object.defineProperty(e, 'pointerType', { value: pointerType });
  return e;
}

// Toque: pointerdown (touch), o foco que o navegador dá ao botão e o clique.
async function tocar(b: HTMLButtonElement, f: ComponentFixture<unknown>): Promise<void> {
  b.dispatchEvent(ponteiro('pointerdown', 'touch'));
  if (document.activeElement !== b) b.focus();
  b.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
  await bombear(f);
}

async function esc(f: ComponentFixture<unknown>): Promise<void> {
  document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  await bombear(f);
}

afterEach(() => {
  localStorage.clear();
  (document.activeElement as HTMLElement | null)?.blur?.();
});

// ==========================================================================================
describe('Spec 11: CA11.1 catálogo x fontes', () => {
  // 68 da spec 11 + 21 da spec 13 (acesso.soLeitura, login.usuario, senha.regras, usuarios.* e
  // auditoria.comoFunciona) + 7 da spec 14 (indicadores.* e usuarios.funcao.atendimento_indicadores)
  // + 7 da spec 12 (atendimento.config.provedor e atendimento.nuvem.*)
  // Spec 17: + usuarios.funcao.atendimento_integracao, docs.integracao.comoFunciona e docs.integracao.teste
  // Spec 27: + numeros.comandos, atendimento.config.papel e atendimento.comandos.{explicacao, autorizados,
  // comoFunciona}
  // Spec 25: + atendimento.envio.apoio e usuarios.funcao.atendimento_envio
  // Spec 26: + envios.ritmo.apoio, envios.comoFunciona e usuarios.funcao.atendimento_envio_massa
  // Spec 30: + usuarios.funcao.logs e logs.comoFunciona
  // Spec 33: + topo.numeros
  // Spec 39 (D10): - atendimento.devolver (a explicação virou texto visível abaixo do botão)
  // Spec 42: + usuarios.funcao.atendimento_assistente, docs.assistente.comoFunciona
  it('CA11.1 o catálogo tem as 122 chaves e nenhuma entrada sem nível conhecido', () => {
    expect(CHAVES.length).toBe(122);
    for (const c of CHAVES) expect(['dica', 'apoio', 'como-funciona'], c).toContain(ENTRADAS[c].nivel);
  });

  it('CA11.1 toda chave do catálogo é usada em algum template ou constante de página', async () => {
    const fontes = await fontesDoApp();
    const semUso: string[] = [];
    for (const chave of CHAVES) {
      const usada = [...fontes].some(
        ([arq, src]) =>
          !arq.endsWith('shared/ajuda/textos.ts') && (src.includes(`"${chave}"`) || src.includes(`'${chave}'`)),
      );
      if (!usada) semUso.push(chave);
    }
    expect(semUso).toEqual([]);
  });

  it('CA11.1 todo app-ajuda/app-apoio/app-como-funciona com chave fixa usa chave que existe e do nível certo', async () => {
    const fontes = await fontesDoApp();
    const nivelDo: Record<string, EntradaAjuda['nivel']> = {
      'app-ajuda': 'dica',
      'app-apoio': 'apoio',
      'app-como-funciona': 'como-funciona',
    };
    const problemas: string[] = [];
    let total = 0;
    for (const [arq, src] of fontes) {
      // Os próprios componentes citam o seletor nos comentários
      if (arq.includes('shared/ajuda/')) continue;
      for (const m of src.matchAll(/<(app-ajuda|app-apoio|app-como-funciona)\b([^>]*?)\/?>/g)) {
        const attrs = m[2];
        const fixa = /(?:^|\s)chave="([^"]*)"/.exec(attrs);
        const dinamica = /\[chave\]="([^"]*)"/.exec(attrs);
        if (!fixa && !dinamica) problemas.push(`${arq}: <${m[1]}> sem chave`);
        if (!fixa) continue;
        total++;
        const e = entradaAjudaSilenciosa(fixa[1]);
        if (!e) problemas.push(`${arq}: chave inexistente "${fixa[1]}"`);
        else if (e.nivel !== nivelDo[m[1]]) problemas.push(`${arq}: <${m[1]}> com "${fixa[1]}" (${e.nivel})`);
      }
    }
    expect(problemas).toEqual([]);
    expect(total).toBeGreaterThan(50);
  });

  it('CA11.1 chaves dinâmicas ([chave]): as chaves da página têm o nível do componente que as recebe', async () => {
    const fontes = await fontesDoApp();
    const nivelDo: Record<string, EntradaAjuda['nivel']> = {
      'app-ajuda': 'dica',
      'app-apoio': 'apoio',
      'app-como-funciona': 'como-funciona',
    };
    const problemas: string[] = [];
    for (const [arq, src] of fontes) {
      if (arq.endsWith('shared/ajuda/textos.ts')) continue;
      const dinamicos = new Set(
        [...src.matchAll(/<(app-ajuda|app-apoio|app-como-funciona)\b[^>]*\[chave\]=/g)].map((m) => m[1]),
      );
      if (!dinamicos.size) continue;
      const fixas = new Set([...src.matchAll(/\schave="([^"]*)"/g)].map((m) => m[1]));
      // Spec 38: as abas Limites e Equipe recebem as chaves de ajuda dos campos numéricos da constante CAMPOS,
      // que mora em numeros/numero/campos-numericos.ts (importada pelas duas)
      const campos = [...fontes].find(([a]) => a.endsWith('numeros/numero/campos-numericos.ts'))?.[1] ?? '';
      const origem = /from '\.\/campos-numericos'/.test(src) ? `${src}\n${campos}` : src;
      const literais = [...origem.matchAll(/'([a-zA-Z]+(?:\.[a-zA-Z_]+)+)'/g)]
        .map((m) => m[1])
        .filter((k) => entradaAjudaSilenciosa(k) && !fixas.has(k));
      expect(literais.length, `${arq}: nenhuma chave em constante`).toBeGreaterThan(0);
      const niveis = new Set([...dinamicos].map((d) => nivelDo[d]));
      for (const k of literais) {
        if (!niveis.has(entradaAjudaSilenciosa(k)!.nivel)) problemas.push(`${arq}: "${k}" não serve a ${[...dinamicos]}`);
      }
    }
    expect(problemas).toEqual([]);
  });

  it('CA11.1 chave desconhecida não quebra: some e avisa no console', async () => {
    configurar();
    const erro = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    try {
      const f = TestBed.createComponent(HostDinamico);
      f.componentInstance.chave.set('nao.existe');
      await bombear(f);
      expect(f.nativeElement.querySelector('button')).toBeNull();
      expect(erro).toHaveBeenCalled();
      // Chave de outro nível no componente errado também some
      erro.mockClear();
      f.componentInstance.chave.set('numeros.apelido');
      await bombear(f);
      expect(f.nativeElement.querySelector('button')).toBeNull();
      expect(erro).toHaveBeenCalled();
      // Com uma chave boa, volta
      f.componentInstance.chave.set('agentes.modelo');
      await bombear(f);
      expect(f.nativeElement.querySelector('button')).not.toBeNull();
      // "__proto__" e "constructor" não são chaves
      for (const ruim of ['__proto__', 'constructor', 'toString', '', ' agentes.modelo']) {
        expect(entradaAjudaSilenciosa(ruim), ruim).toBeNull();
      }
    } finally {
      erro.mockRestore();
    }
  });
});

function entradaAjudaSilenciosa(chave: string): EntradaAjuda | null {
  const erro = vi.spyOn(console, 'error').mockImplementation(() => undefined);
  try {
    return entradaAjuda(chave);
  } finally {
    erro.mockRestore();
  }
}

// ==========================================================================================
describe('Spec 11: CA11.2 regras de texto', () => {
  const PROIBIDOS = /\b(jid|wa_msg_id|numero_id|conversa_id|remoteJid|null|undefined|NaN)\b/i;

  it('CA11.2 nenhum texto vazio ou só espaços', () => {
    const vazios = textos().filter((t) => !t.texto || !t.texto.trim());
    expect(vazios.map((t) => `${t.chave} ${t.onde}`)).toEqual([]);
  });

  it('CA11.2 nenhum texto passa do limite do seu nível (dica 160, apoio 200, frase 200)', () => {
    expect([LIMITE_DICA, LIMITE_APOIO, LIMITE_FRASE]).toEqual([160, 200, 200]);
    const longos = textos().filter((t) => [...t.texto].length > t.limite);
    expect(longos.map((t) => `${t.chave} ${t.onde}: ${[...t.texto].length}/${t.limite}`)).toEqual([]);
  });

  it('CA11.2 nenhum texto termina com "!" nem tem ponto de exclamação', () => {
    const com = textos().filter((t) => /!\s*$/.test(t.texto) || t.texto.includes('!'));
    expect(com.map((t) => `${t.chave} ${t.onde}`)).toEqual([]);
  });

  it('CA11.2 nenhum jargão de código: jid, wa_msg_id, numero_id, conversa_id (nem null/undefined/NaN)', () => {
    const com = textos().filter((t) => PROIBIDOS.test(t.texto) || /\[object |=>|\$\{/.test(t.texto));
    expect(com.map((t) => `${t.chave} ${t.onde}: ${t.texto}`)).toEqual([]);
  });

  it('CA11.2 "Como funciona" com 2 a 6 frases (ou uma tabela pequena)', () => {
    expect(FRASES_COMO_FUNCIONA).toEqual({ minimo: 2, maximo: 6 });
    const ruins: string[] = [];
    for (const c of CHAVES) {
      const e = ENTRADAS[c];
      if (e.nivel !== 'como-funciona') continue;
      const n = e.frases?.length ?? 0;
      if (e.tabela) {
        if (n > FRASES_COMO_FUNCIONA.maximo) ruins.push(`${c}: ${n} frases`);
        if (!e.tabela.linhas.length || e.tabela.linhas.length > 6) ruins.push(`${c}: tabela com ${e.tabela.linhas.length}`);
      } else if (n < FRASES_COMO_FUNCIONA.minimo || n > FRASES_COMO_FUNCIONA.maximo) {
        ruins.push(`${c}: ${n} frases`);
      }
    }
    expect(ruins).toEqual([]);
  });

  it('CA11.2 sentence case, sem espaço sobrando e sem frase colada pela concatenação', () => {
    const ruins: string[] = [];
    for (const t of textos()) {
      const s = t.texto;
      if (s !== s.trim()) ruins.push(`${t.chave} ${t.onde}: espaço nas pontas`);
      if (/ {2,}/.test(s)) ruins.push(`${t.chave} ${t.onde}: espaço duplo`);
      if (/[a-zà-ú][.;:?][A-Za-zÀ-ú]/.test(s.replace(/https?:\/\/\S*/g, '').replace(/\b(e\.g|ex|i\.e)\./g, '')))
        ruins.push(`${t.chave} ${t.onde}: frase colada "${s}"`);
      if (/[a-zà-ú][A-ZÀ-Ú][a-zà-ú]/.test(s.replace(/WhatsApp/g, ''))) ruins.push(`${t.chave} ${t.onde}: palavras coladas "${s}"`);
      if (/^[a-zà-ú]/.test(s)) ruins.push(`${t.chave} ${t.onde}: começa minúsculo`);
      if (['texto', 'frase 0', 'frase 1', 'frase 2', 'frase 3', 'frase 4', 'frase 5'].includes(t.onde) && !/[.)]$/.test(s))
        ruins.push(`${t.chave} ${t.onde}: frase sem ponto final`);
      // Título e rótulo em sentence case: nada de Title Case nem caixa alta
      if (['titulo', 'rotulo'].includes(t.onde) && /^[A-ZÀ-Ú]{4,}/.test(s)) ruins.push(`${t.chave} ${t.onde}: caixa alta`);
      // Title Case ("Modos Do Número"): palavra comum maiúscula no meio
      if (['titulo', 'rotulo'].includes(t.onde) && /\s(Do|Da|De|E|Na|No|Para|Com)\s/.test(s))
        ruins.push(`${t.chave} ${t.onde}: Title Case`);
    }
    expect(ruins).toEqual([]);
  });

  it('CA11.2 rótulo de dica e título de bloco não repetem o prefixo da ajuda', () => {
    for (const c of CHAVES) {
      const e = ENTRADAS[c];
      if (e.nivel === 'dica') expect(e.rotulo, c).not.toMatch(/^ajuda/i);
      if (e.nivel === 'como-funciona') expect(e.titulo, c).not.toMatch(/^como funciona/i);
    }
  });

  it('CA11.2 nenhum texto de ajuda solto: o catálogo não tem texto duplicado entre chaves', () => {
    const vistos = new Map<string, string>();
    const dup: string[] = [];
    for (const t of textos()) {
      if (!['texto'].includes(t.onde)) continue;
      const k = t.texto.toLowerCase();
      if (vistos.has(k)) dup.push(`${t.chave} = ${vistos.get(k)}`);
      vistos.set(k, t.chave);
    }
    expect(dup).toEqual([]);
  });
});

// ==========================================================================================
describe('Spec 11: CA11.6 os padrões citados vêm das constantes', () => {
  const copia = {
    padroes: { ...PADROES_ATENDIMENTO },
    regras: { ...REGRAS_ATENDIMENTO },
    janela: { ...JANELA_MEMORIA },
    prazo: { ...PRAZO_SERVICO },
  };
  afterEach(() => {
    Object.assign(PADROES_ATENDIMENTO, copia.padroes);
    Object.assign(REGRAS_ATENDIMENTO, copia.regras);
    Object.assign(JANELA_MEMORIA, copia.janela);
    Object.assign(PRAZO_SERVICO, copia.prazo);
  });

  function tudo(chave: keyof typeof TEXTOS): string {
    return textos()
      .filter((t) => t.chave === chave)
      .map((t) => t.texto)
      .join(' | ');
  }

  it('CA11.6 os textos de hoje citam os valores atuais (30 min, 2 min, 8, 30, 12, 10, 3 avisos, 2 falhas)', () => {
    expect(tudo('atendimento.config.paraEVolta')).toContain(`${PADROES_ATENDIMENTO.retorno_ia_min} min`);
    expect(tudo('atendimento.config.carencia')).toContain('(2 min)');
    expect(tudo('atendimento.modo.humano_primeiro')).toContain('2 min');
    expect(tudo('atendimento.config.agrupamento')).toContain('Padrão: 8.');
    expect(tudo('atendimento.config.maxHora')).toContain('Padrão: 30.');
    expect(tudo('atendimento.config.maxTurnos')).toContain('Padrão: 12.');
    expect(tudo('atendimento.config.alerta')).toContain('Padrão: 10.');
    expect(tudo('atendimento.config.alerta')).toContain('3 avisos');
    expect(tudo('atendimento.transferencia')).toContain('2 falhas');
    expect(tudo('atendimento.config.fuso')).toContain('America/Sao_Paulo');
    expect(tudo('conversas.memoria')).toContain('60 mensagens');
    expect(tudo('conversas.memoria')).toContain('30 mais recentes');
    expect(tudo('servicos.comoFunciona')).toContain('10 segundos');
    expect(tudo('topo.whatsapp')).toContain(`${INTERVALO_STATUS_MS / 1000} segundos`);
    expect(tudo('aguardando.tempo')).toContain(`${INTERVALO_ATENDIMENTO_MS / 1000} segundos`);
  });

  const casos: [string, () => void, keyof typeof TEXTOS, string][] = [
    ['carencia_s', () => (PADROES_ATENDIMENTO.carencia_s = 300), 'atendimento.config.carencia', 'Padrão: 300 (5 min)'],
    ['carencia_s no modo', () => (PADROES_ATENDIMENTO.carencia_s = 300), 'atendimento.modo.humano_primeiro', '5 min'],
    ['carencia_s na tabela', () => (PADROES_ATENDIMENTO.carencia_s = 90), 'atendimento.config.modos', '90 s'],
    ['agrupamento_s', () => (PADROES_ATENDIMENTO.agrupamento_s = 15), 'atendimento.config.agrupamento', 'Padrão: 15.'],
    ['agrupamento_s na tabela', () => (PADROES_ATENDIMENTO.agrupamento_s = 15), 'atendimento.config.modos', '15 s'],
    ['retorno_ia_min', () => (PADROES_ATENDIMENTO.retorno_ia_min = 45), 'atendimento.config.retorno', 'Padrão: 45.'],
    ['retorno_ia_min no bloco', () => (PADROES_ATENDIMENTO.retorno_ia_min = 45), 'atendimento.config.paraEVolta', '45 min'],
    ['max_respostas_hora', () => (PADROES_ATENDIMENTO.max_respostas_hora = 77), 'atendimento.config.maxHora', 'Padrão: 77.'],
    ['max_turnos_ia', () => (PADROES_ATENDIMENTO.max_turnos_ia = 9), 'atendimento.config.maxTurnos', 'Padrão: 9.'],
    ['alerta_sem_resposta_min', () => (PADROES_ATENDIMENTO.alerta_sem_resposta_min = 25), 'atendimento.config.alerta', 'Padrão: 25.'],
    ['fuso', () => (PADROES_ATENDIMENTO.fuso = 'America/Manaus'), 'atendimento.config.fuso', 'America/Manaus'],
    ['avisosPorTransferencia', () => (REGRAS_ATENDIMENTO.avisosPorTransferencia = 5), 'atendimento.config.alerta', '5 avisos'],
    ['avisosPorTransferencia (bloco)', () => (REGRAS_ATENDIMENTO.avisosPorTransferencia = 5), 'atendimento.transferencia', '5 avisos'],
    ['avisosPorTransferencia (fila)', () => (REGRAS_ATENDIMENTO.avisosPorTransferencia = 5), 'aguardando.realerta', '5 avisos'],
    ['falhasParaTransferir', () => (REGRAS_ATENDIMENTO.falhasParaTransferir = 4), 'atendimento.transferencia', '4 falhas'],
    ['JANELA_MEMORIA.maximo', () => (JANELA_MEMORIA.maximo = 90), 'conversas.memoria', '90 mensagens'],
    ['JANELA_MEMORIA.minimo', () => (JANELA_MEMORIA.minimo = 40), 'conversas.memoria', '40 mais recentes'],
    ['PRAZO_SERVICO', () => (PRAZO_SERVICO.segundos = 25), 'servicos.comoFunciona', '25 segundos'],
  ];
  for (const [nome, trocar, chave, esperado] of casos) {
    it(`CA11.6 trocar ${nome} muda o texto de ${chave}`, () => {
      const antes = tudo(chave);
      expect(antes).not.toContain(esperado);
      trocar();
      expect(tudo(chave)).toContain(esperado);
    });
  }

  it('CA11.6 duracao(): minutos só quando fecha, senão segundos', () => {
    expect(duracao(120)).toBe('2 min');
    expect(duracao(60)).toBe('1 min');
    expect(duracao(90)).toBe('90 s');
    expect(duracao(8)).toBe('8 s');
    expect(duracao(0)).toBe('0 s');
    expect(duracao(1800)).toBe('30 min');
  });

  it('CA11.6 o catálogo não repete à mão os valores das constantes que importa', async () => {
    const fonte = await lerDoRepo('src', 'app', 'shared', 'ajuda', 'textos.ts');
    // Nada de "30 min", "2 min", "120", "10 segundos", "60 mensagens" escritos como texto
    const literais = [...fonte.matchAll(/'([^'\n]*)'/g)].map((m) => m[1]);
    const suspeitos = literais.filter((l) =>
      /\b(30 min|2 min|120\b|10 segundos|30 segundos|60 mensagens|30 mais recentes|America\/Sao_Paulo|3 avisos|2 falhas)/.test(l),
    );
    expect(suspeitos).toEqual([]);
  });

  it('CA11.6 na tela: apoio da carência renderizado muda com a constante', async () => {
    configurar();
    @Component({
  selector: 'qa-host-8',
  imports: [Apoio], template: `<app-apoio id="x" chave="atendimento.config.carencia" />` })
    class H {}
    PADROES_ATENDIMENTO.carencia_s = 600;
    const f = TestBed.createComponent(H);
    await bombear(f);
    expect(f.nativeElement.textContent).toContain('Padrão: 600 (10 min)');
  });

  it('CA11.6 na tela: "Memória" aberto mostra a janela da constante', async () => {
    configurar();
    falso.status.set(status('PESSOAL'));
    @Component({
  selector: 'qa-host-9',
  imports: [ComoFunciona], template: `<app-como-funciona chave="conversas.memoria" />` })
    class H {}
    JANELA_MEMORIA.maximo = 100;
    JANELA_MEMORIA.minimo = 50;
    const f = TestBed.createComponent(H);
    await bombear(f);
    (f.nativeElement.querySelector('button') as HTMLButtonElement).click();
    await bombear(f);
    expect(f.nativeElement.textContent).toContain('Passando de 100 mensagens');
    expect(f.nativeElement.textContent).toContain('as 50 mais recentes');
  });
});

// ==========================================================================================
describe('Spec 11: CA11.3 dica (app-ajuda)', () => {
  beforeEach(() => configurar());

  it('CA11.3 o ícone tem nome acessível "Ajuda: <rótulo>" e o texto fica em aria-describedby', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    expect(b.getAttribute('aria-label')).toBe('Ajuda: Modelo');
    expect(b.getAttribute('type')).toBe('button');
    const id = b.getAttribute('aria-describedby')!;
    expect(id).toBeTruthy();
    const desc = document.getElementById(id)!;
    expect(desc).not.toBeNull();
    expect(desc.textContent!.trim()).toBe(textoDe(TEXTOS['agentes.modelo'].texto));
    // O texto descrito não aparece na tela (só o leitor de tela o lê, como descrição)
    expect(desc.hidden).toBe(true);
    // O ícone é decorativo; o botão não tem texto próprio (não é lido duas vezes)
    expect(b.querySelector('ng-icon')!.getAttribute('aria-hidden')).toBe('true');
    expect((b.textContent ?? '').trim()).toBe('');
    expect(b.hasAttribute('title')).toBe(false);
  });

  it('CA11.3 leitor de tela: o rótulo visível do comRotulo é aria-hidden (não lido duas vezes)', async () => {
    const f = TestBed.createComponent(HostComRotulo);
    await bombear(f);
    const el = f.nativeElement as HTMLElement;
    const visivel = el.querySelector('app-ajuda > span[aria-hidden="true"]');
    expect(visivel?.textContent?.trim()).toBe('IA');
    expect(botao(el).getAttribute('aria-label')).toBe('Ajuda: IA');
  });

  it('CA11.3 ids únicos: duas dicas na tela não apontam para o mesmo texto', async () => {
    const f = TestBed.createComponent(HostTres);
    await bombear(f);
    const ids = Array.from(f.nativeElement.querySelectorAll('app-ajuda button')).map((b) =>
      (b as Element).getAttribute('aria-describedby'),
    );
    expect(new Set(ids).size).toBe(3);
    for (const id of ids) expect(document.querySelectorAll(`[id="${id}"]`).length).toBe(1);
  });

  it('CA11.3 abre no hover do mouse depois do atraso de 300 ms e fecha ao tirar o mouse', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    involucro(f.nativeElement).dispatchEvent(ponteiro('pointerenter', 'mouse'));
    await esperar(ATRASO_TOOLTIP_MS - 150, f);
    expect(tooltipsAbertos()).toEqual([]);
    await esperar(DEPOIS_DO_ATRASO, f);
    const t = tooltipsAbertos();
    expect(t.length).toBe(1);
    expect(t[0].textContent).toContain('O modelo de IA');
    involucro(f.nativeElement).dispatchEvent(ponteiro('pointerleave', 'mouse'));
    await esperar(30, f);
    expect(tooltipsAbertos()).toEqual([]);
  });

  it('CA11.3 abre no foco pelo teclado (Tab) e fecha ao tirar o foco', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    b.focus();
    expect(document.activeElement).toBe(b);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
    // O botão continua apontando para o próprio texto enquanto o tooltip está aberto
    expect(document.getElementById(b.getAttribute('aria-describedby')!)!.textContent).toContain('O modelo de IA');
    b.blur();
    await esperar(30, f);
    expect(tooltipsAbertos()).toEqual([]);
    expect(document.getElementById(b.getAttribute('aria-describedby')!)).not.toBeNull();
  });

  it('CA11.3 fecha com Esc (com o foco ainda no botão) e reabre ao focar de novo', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    b.focus();
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
    await esc(f);
    await esperar(30, f);
    expect(tooltipsAbertos()).toEqual([]);
    expect(document.activeElement).toBe(b);
    b.blur();
    b.focus();
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
  });

  it('CA11.3 Esc durante o atraso cancela a abertura', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    botao(f.nativeElement).focus();
    await esperar(50, f);
    await esc(f);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos()).toEqual([]);
  });

  it('CA11.3 toque abre; o segundo toque fecha; o terceiro abre de novo', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    // O toque não abre pelo pointerenter (o brain ignora toque)
    involucro(f.nativeElement).dispatchEvent(ponteiro('pointerenter', 'touch'));
    await tocar(b, f);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
    await tocar(b, f);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos()).toEqual([]);
    await tocar(b, f);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
  });

  it('CA11.3 toque abre e o toque fora (blur) fecha; o próximo toque reabre', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    await tocar(b, f);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
    (f.nativeElement.querySelector('#campo') as HTMLInputElement).focus();
    await esperar(30, f);
    expect(tooltipsAbertos()).toEqual([]);
    await tocar(b, f);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
  });

  it('CA11.3 toque abre, Esc fecha, e o próximo toque abre (não precisa de dois)', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    await tocar(b, f);
    await esperar(DEPOIS_DO_ATRASO, f);
    await esc(f);
    await esperar(30, f);
    expect(tooltipsAbertos()).toEqual([]);
    await tocar(b, f);
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
  });

  it('CA11.3 toque que não vira clique (rolagem cancelada) não trava o foco por teclado depois', async () => {
    // Aparelho híbrido: o dedo encosta no ícone ao rolar (pointerdown touch + pointercancel, sem
    // clique) e depois a pessoa usa o Tab. O foco pelo teclado tem que abrir a dica.
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    b.dispatchEvent(ponteiro('pointerdown', 'touch'));
    b.dispatchEvent(ponteiro('pointercancel', 'touch'));
    await bombear(f);
    b.focus();
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
  });

  it('CA11.3 clique do mouse (ou Enter/Espaço) no ícone não fecha a dica aberta pelo foco', async () => {
    const f = TestBed.createComponent(HostDica);
    await bombear(f);
    const b = botao(f.nativeElement);
    b.dispatchEvent(ponteiro('pointerdown', 'mouse'));
    b.focus();
    b.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos().length).toBe(1);
    b.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    await esperar(30, f);
    expect(tooltipsAbertos().length).toBe(1);
  });

  it('vários tooltips seguidos por Tab: só um aberto por vez, sempre o do foco', async () => {
    const f = TestBed.createComponent(HostTres);
    await bombear(f);
    const textosEsperados = ['O modelo de IA', 'Endereço que recebe', 'Gasto desde a meia-noite'];
    for (let i = 0; i < 3; i++) {
      const b = botao(f.nativeElement, i);
      if (i > 0) botao(f.nativeElement, i - 1).blur();
      b.focus();
      await esperar(DEPOIS_DO_ATRASO, f);
      const abertos = tooltipsAbertos();
      expect(abertos.length, `Tab ${i}`).toBe(1);
      expect(abertos[0].textContent).toContain(textosEsperados[i]);
    }
    botao(f.nativeElement, 2).blur();
    await esperar(30, f);
    expect(tooltipsAbertos()).toEqual([]);
  });

  it('vários por Tab rápido (antes do atraso): nenhum tooltip fica preso aberto', async () => {
    const f = TestBed.createComponent(HostTres);
    await bombear(f);
    for (let i = 0; i < 3; i++) {
      if (i > 0) botao(f.nativeElement, i - 1).blur();
      botao(f.nativeElement, i).focus();
      await esperar(40, f);
    }
    botao(f.nativeElement, 2).blur();
    await esperar(DEPOIS_DO_ATRASO, f);
    expect(tooltipsAbertos()).toEqual([]);
    expect(document.querySelectorAll('[role="tooltip"][data-state="open"]').length).toBe(0);
  });

  it('tooltip aberto ao trocar de rota: some junto com a tela (nada fica no overlay)', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/tela');
    await bombear(h.fixture);
    const b = botao(h.routeNativeElement!);
    b.focus();
    await esperar(DEPOIS_DO_ATRASO, h.fixture);
    expect(tooltipsAbertos().length).toBe(1);
    await h.navigateByUrl('/outra');
    await esperar(50, h.fixture);
    expect(h.routeNativeElement!.textContent).toContain('outra tela');
    expect(document.querySelectorAll('[role="tooltip"]').length).toBe(0);
    const container = document.querySelector('.cdk-overlay-container');
    expect(container?.textContent?.trim() ?? '').toBe('');
  });

  it('dica com perfil e rótulo dinâmico: trocar a chave troca nome, texto e tooltip', async () => {
    const f = TestBed.createComponent(HostDinamico);
    await bombear(f);
    const b1 = botao(f.nativeElement);
    expect(b1.getAttribute('aria-label')).toBe('Ajuda: Modelo');
    f.componentInstance.chave.set('servicos.testar');
    await bombear(f);
    const b2 = botao(f.nativeElement);
    expect(b2.getAttribute('aria-label')).toBe('Ajuda: Testar envio');
    expect(document.getElementById(b2.getAttribute('aria-describedby')!)!.textContent).toContain('ping');
  });
});

// ==========================================================================================
describe('Spec 11: tooltip na borda, em 360px e com movimento reduzido', () => {
  let original: typeof Element.prototype.getBoundingClientRect;
  const descritores: [object, string, PropertyDescriptor | undefined][] = [];
  function fixar(alvo: object, nome: string, valor: number): void {
    descritores.push([alvo, nome, Object.getOwnPropertyDescriptor(alvo, nome)]);
    Object.defineProperty(alvo, nome, { configurable: true, value: valor });
  }
  let origem: { left: number; top: number };
  const LARGURA = 360;
  const ALTURA = 640;
  const BALAO = { w: 280, h: 52 };

  function rect(l: number, t: number, w: number, h: number): DOMRect {
    return { left: l, top: t, width: w, height: h, right: l + w, bottom: t + h, x: l, y: t, toJSON() {} } as DOMRect;
  }

  beforeEach(() => {
    configurar();
    fixar(window, 'innerWidth', LARGURA);
    fixar(window, 'innerHeight', ALTURA);
    fixar(document.documentElement, 'clientWidth', LARGURA);
    fixar(document.documentElement, 'clientHeight', ALTURA);
    original = Element.prototype.getBoundingClientRect;
    Element.prototype.getBoundingClientRect = function (this: Element) {
      if (this.classList.contains('cdk-overlay-pane')) return rect(0, 0, BALAO.w, BALAO.h);
      if (this.matches('app-ajuda > span.otz-ajuda__involucro')) return rect(origem.left, origem.top, 20, 20);
      if (this === document.documentElement) return rect(0, 0, LARGURA, ALTURA);
      return rect(0, 0, 0, 0);
    };
  });

  afterEach(() => {
    Element.prototype.getBoundingClientRect = original;
    for (const [alvo, nome, d] of descritores.splice(0).reverse()) {
      if (d) Object.defineProperty(alvo, nome, d);
      else delete (alvo as Qualquer)[nome];
    }
  });

  // Onde o balão fica na horizontal, pelos estilos que o CDK aplicou (caixa flexível ou posição exata).
  function extensaoHorizontal(): { esquerda: number; direita: number } {
    const caixa = document.querySelector<HTMLElement>('.cdk-overlay-connected-position-bounding-box')!;
    const painel = caixa.querySelector<HTMLElement>('.cdk-overlay-pane')!;
    const tx = Number(/translateX\((-?[\d.]+)px\)/.exec(painel.style.transform)?.[1] ?? 0);
    if (painel.style.position !== 'static') {
      // Posição exata (empurrado para dentro da tela)
      const esq = painel.style.left ? parseFloat(painel.style.left) : LARGURA - parseFloat(painel.style.right) - BALAO.w;
      return { esquerda: esq + tx, direita: esq + tx + BALAO.w };
    }
    const largura = parseFloat(caixa.style.width) || LARGURA;
    const caixaEsq =
      caixa.style.left && caixa.style.left !== 'auto'
        ? parseFloat(caixa.style.left)
        : LARGURA - parseFloat(caixa.style.right) - largura;
    const alinhamento = caixa.style.alignItems || 'flex-start';
    let esq = caixaEsq;
    if (alinhamento === 'flex-end') esq = caixaEsq + largura - BALAO.w;
    else if (alinhamento === 'center') esq = caixaEsq + (largura - BALAO.w) / 2;
    return { esquerda: esq + tx, direita: esq + tx + BALAO.w };
  }

  for (const [nome, pos] of [
    ['na borda direita', { left: LARGURA - 22, top: 200 }],
    ['na borda esquerda', { left: 2, top: 200 }],
    ['no canto de cima à direita', { left: LARGURA - 22, top: 2 }],
    ['no canto de baixo à esquerda', { left: 2, top: ALTURA - 22 }],
    ['no meio da tela de 360px', { left: LARGURA / 2 - 10, top: 300 }],
  ] as const) {
    it(`tooltip ${nome}: fica inteiro dentro dos 360px (8px de margem), sem cortar`, async () => {
      origem = pos;
      const f = TestBed.createComponent(HostDica);
      await bombear(f);
      botao(f.nativeElement).focus();
      await esperar(DEPOIS_DO_ATRASO, f);
      expect(tooltipsAbertos().length).toBe(1);
      const { esquerda, direita } = extensaoHorizontal();
      expect(esquerda, `esquerda ${esquerda}`).toBeGreaterThanOrEqual(8);
      expect(direita, `direita ${direita}`).toBeLessThanOrEqual(LARGURA - 8);
    });
  }

  it('balão nunca mais largo que a tela menos 16px, quebra palavras longas e não força uma linha só', () => {
    expect(CLASSES_TOOLTIP).toContain('max-w-[min(280px,calc(100vw-16px))]');
    expect(CLASSES_TOOLTIP).toContain('break-words');
    expect(CLASSES_TOOLTIP).toContain('whitespace-normal');
    expect(CLASSES_TOOLTIP).not.toMatch(/(^|\s)(w|min-w)-\[|whitespace-nowrap|(^|\s)w-(72|80|96)\b/);
  });

  it('não cria rolagem horizontal: o overlay do CDK é fixo (overlay-prebuilt.css importado)', async () => {
    const estilos = await lerDoRepo('src', 'styles.css');
    expect(estilos).toMatch(/@import ['"]@angular\/cdk\/overlay-prebuilt\.css['"]/);
    const prebuilt = await lerDoRepo('node_modules', '@angular', 'cdk', 'overlay-prebuilt.css');
    expect(prebuilt.replace(/\s/g, '')).toMatch(/\.cdk-overlay-container[^{]*\{[^}]*position:fixed/);
  });

  it('tokens do DESIGN.md: fundo ink, texto surface 12px, raio sm, sem sombra, sem seta', () => {
    for (const c of ['bg-ink', 'text-surface', 'text-xs', 'rounded-sm']) expect(CLASSES_TOOLTIP).toContain(c);
    expect(CLASSES_TOOLTIP).not.toMatch(/\bshadow/);
    expect(ATRASO_TOOLTIP_MS).toBe(300);
  });

  it('prefers-reduced-motion: a única animação do balão é motion-safe, e o styles.css zera animações no reduce', async () => {
    const animacoes = CLASSES_TOOLTIP.split(/\s+/).filter((c) => /animate|transition|duration/.test(c));
    expect(animacoes.length).toBeGreaterThan(0);
    for (const c of animacoes) expect(c, c).toMatch(/^motion-safe:/);
    const estilos = await lerDoRepo('src', 'styles.css');
    const bloco = /@media\s*\(prefers-reduced-motion:\s*reduce\)\s*\{([\s\S]*?)\r?\n\s*\}\r?\n/.exec(estilos);
    expect(bloco).not.toBeNull();
    expect(bloco![1]).toMatch(/animation-duration:\s*0\.01ms\s*!important/);
    expect(bloco![1]).toMatch(/transition-duration:\s*0\.01ms\s*!important/);
    expect(estilos).toMatch(/--animate-abrir:\s*abrir var\(--duracao-feedback\)/);
  });

  it('prefers-reduced-motion: o chevron do "Como funciona" só gira com motion-safe', async () => {
    const f = TestBed.createComponent(HostComoFunciona);
    await bombear(f);
    const icones = Array.from((f.nativeElement as HTMLElement).querySelectorAll('ng-icon'));
    expect(icones.length).toBeGreaterThan(0);
    for (const i of icones) {
      for (const c of (i.getAttribute('class') ?? '').split(/\s+/)) {
        if (/transition|animate|duration/.test(c)) expect(c).toMatch(/^motion-safe:/);
      }
    }
  });
});

// ==========================================================================================
describe('Spec 11: CA11.5 "Como funciona"', () => {
  beforeEach(() => configurar());

  function blocos(f: ComponentFixture<unknown>): HTMLElement[] {
    return Array.from((f.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('app-como-funciona'));
  }
  function gatilho(b: HTMLElement): HTMLButtonElement {
    return b.querySelector('button[aria-expanded]')!;
  }
  function corpo(b: HTMLElement): HTMLElement {
    return b.querySelector<HTMLElement>(`#${gatilho(b).getAttribute('aria-controls')}`)!;
  }

  it('CA11.5 começa fechado: aria-expanded=false, corpo oculto e sem o conteúdo no DOM', async () => {
    const f = TestBed.createComponent(HostComoFunciona);
    await bombear(f);
    for (const b of blocos(f)) {
      expect(gatilho(b).getAttribute('aria-expanded')).toBe('false');
      expect(corpo(b).hidden).toBe(true);
      expect(corpo(b).querySelector('p, table')).toBeNull();
      expect(gatilho(b).textContent).toMatch(/^\s*Como funciona: /);
    }
    expect(gatilho(blocos(f)[0]).textContent).toContain('Modos do número');
  });

  it('CA11.5 abre e fecha por teclado: botão nativo focável (Enter e Espaço), ligado ao corpo', async () => {
    const f = TestBed.createComponent(HostComoFunciona);
    await bombear(f);
    const b = blocos(f)[0];
    const g = gatilho(b);
    expect(g.tagName).toBe('BUTTON');
    expect(g.getAttribute('type')).toBe('button');
    expect(g.tabIndex).toBe(0);
    expect(g.disabled).toBe(false);
    g.focus();
    expect(document.activeElement).toBe(g);
    // Enter/Espaço num <button> nativo disparam o clique; o jsdom não sintetiza, então clicamos
    g.click();
    await bombear(f);
    expect(g.getAttribute('aria-expanded')).toBe('true');
    expect(corpo(b).hidden).toBe(false);
    expect(corpo(b).querySelectorAll('tbody tr').length).toBe(5);
    expect(document.activeElement).toBe(g);
    g.click();
    await bombear(f);
    expect(g.getAttribute('aria-expanded')).toBe('false');
    expect(corpo(b).querySelector('table')).toBeNull();
    // A região é rotulada pelo próprio botão
    const regiao = b.querySelector('section')!;
    expect(regiao.getAttribute('aria-labelledby')).toBe(g.id);
  });

  it('CA11.5 lembra por bloco: reabrir a tela mostra aberto só o bloco que foi aberto', async () => {
    const f = TestBed.createComponent(HostComoFunciona);
    await bombear(f);
    gatilho(blocos(f)[1]).click();
    await bombear(f);
    f.destroy();
    const g = TestBed.createComponent(HostComoFunciona);
    await bombear(g);
    expect(gatilho(blocos(g)[0]).getAttribute('aria-expanded')).toBe('false');
    expect(gatilho(blocos(g)[1]).getAttribute('aria-expanded')).toBe('true');
    expect(corpo(blocos(g)[1]).textContent).toContain('#silenciar');
    // Fechar também é lembrado
    gatilho(blocos(g)[1]).click();
    await bombear(g);
    g.destroy();
    const h = TestBed.createComponent(HostComoFunciona);
    await bombear(h);
    expect(gatilho(blocos(h)[1]).getAttribute('aria-expanded')).toBe('false');
  });

  it('CA11.5 a chave do localStorage é por bloco e não colide com a sessão', async () => {
    localStorage.setItem('assistente.token', 'tok');
    const f = TestBed.createComponent(HostComoFunciona);
    await bombear(f);
    gatilho(blocos(f)[0]).click();
    await bombear(f);
    const chaves = Object.keys(localStorage);
    const doBloco = chaves.filter((k) => k.includes('atendimento.config.modos'));
    expect(doBloco.length).toBe(1);
    expect(doBloco[0]).not.toBe('assistente.token');
    expect(localStorage.getItem('assistente.token')).toBe('tok');
    // Valor estranho gravado por outra versão não abre nem quebra
    localStorage.setItem(doBloco[0], '{"aberto":true}');
    f.destroy();
    const g = TestBed.createComponent(HostComoFunciona);
    await bombear(g);
    expect(gatilho(blocos(g)[0]).getAttribute('aria-expanded')).toBe('false');
  });

  it('CA11.5 trocar a chave do mesmo componente não herda o aberto do bloco anterior', async () => {
    const f = TestBed.createComponent(HostComoFuncionaDinamico);
    await bombear(f);
    gatilho(blocos(f)[0]).click();
    await bombear(f);
    expect(gatilho(blocos(f)[0]).getAttribute('aria-expanded')).toBe('true');
    f.componentInstance.chave.set('custos.comoFunciona');
    await bombear(f);
    expect(gatilho(blocos(f)[0]).getAttribute('aria-expanded')).toBe('false');
    expect(gatilho(blocos(f)[0]).textContent).toContain('De onde vêm os custos');
  });

  for (const [nome, preparar] of [
    [
      'getItem/setItem/removeItem lançam',
      () => {
        vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
          throw new DOMException('negado', 'SecurityError');
        });
        vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
          throw new DOMException('cheio', 'QuotaExceededError');
        });
        vi.spyOn(Storage.prototype, 'removeItem').mockImplementation(() => {
          throw new DOMException('negado', 'SecurityError');
        });
      },
    ],
    [
      'o próprio window.localStorage lança ao ser lido',
      () => {
        vi.spyOn(window, 'localStorage', 'get').mockImplementation(() => {
          throw new DOMException('negado', 'SecurityError');
        });
      },
    ],
  ] as const) {
    it(`CA11.5 localStorage indisponível (${nome}): funciona, só não lembra`, async () => {
      const f = TestBed.createComponent(HostComoFunciona);
      preparar();
      try {
        await bombear(f);
        const b = blocos(f)[0];
        expect(gatilho(b).getAttribute('aria-expanded')).toBe('false');
        gatilho(b).click();
        await bombear(f);
        expect(gatilho(b).getAttribute('aria-expanded')).toBe('true');
        expect(corpo(b).querySelector('table')).not.toBeNull();
        gatilho(b).click();
        await bombear(f);
        expect(gatilho(b).getAttribute('aria-expanded')).toBe('false');
        gatilho(b).click();
        await bombear(f);
        f.destroy();
        const g = TestBed.createComponent(HostComoFunciona);
        await bombear(g);
        expect(gatilho(blocos(g)[0]).getAttribute('aria-expanded')).toBe('false');
      } finally {
        vi.restoreAllMocks();
      }
    });
  }

  it('"Ver na documentação" só aparece quando o guia do perfil tem a seção, com a âncora certa', async () => {
    const f = TestBed.createComponent(HostComoFuncionaDinamico);
    await bombear(f);
    const abrir = async () => {
      const g = gatilho(blocos(f)[0]);
      if (g.getAttribute('aria-expanded') !== 'true') g.click();
      await bombear(f);
    };
    // Sem perfil: sem link
    await abrir();
    expect(blocos(f)[0].querySelector('a')).toBeNull();
    // PESSOAL: o guia pessoal não tem "Parear um celular"
    falso.status.set(status('PESSOAL'));
    await bombear(f);
    expect(blocos(f)[0].querySelector('a')).toBeNull();
    // ATENDIMENTO: tem
    falso.status.set(status('ATENDIMENTO'));
    await bombear(f);
    const a = blocos(f)[0].querySelector('a')!;
    expect(a.textContent?.trim()).toBe('Ver na documentação');
    expect(a.getAttribute('href')).toBe('/docs#parear-um-celular');
  });
});

// ==========================================================================================
describe('Spec 11: CA11.9 ajuda por perfil', () => {
  beforeEach(() => configurar());

  function visiveis(f: ComponentFixture<unknown>): string[] {
    const el = f.nativeElement as HTMLElement;
    return [
      ...Array.from(el.querySelectorAll('app-apoio:not([hidden])'))
        .filter((a) => (a.textContent ?? '').trim())
        .map((a) => a.getAttribute('data-apoio')!),
      ...Array.from(el.querySelectorAll('app-como-funciona:not([hidden])'))
        .filter((a) => a.querySelector('button'))
        .map((a) => a.getAttribute('data-como-funciona')!),
      ...Array.from(el.querySelectorAll('app-ajuda'))
        .filter((a) => a.querySelector('button'))
        .map((a) => a.getAttribute('data-ajuda')!),
    ].sort();
  }

  const COMUNS = ['agentes.modelo', 'numeros.apelido'];
  const SO_PESSOAL = ['conversas.limite', 'conversas.memoria', 'conversas.usoLimite'];

  it('CA11.9 sem perfil (status ainda não chegou): as ajudas marcadas com perfil não aparecem', async () => {
    const f = TestBed.createComponent(HostPerfil);
    await bombear(f);
    expect(visiveis(f)).toEqual([...COMUNS].sort());
    expect(f.nativeElement.querySelector('#a1').hidden).toBe(true);
    expect(f.nativeElement.querySelector('#a1').textContent.trim()).toBe('');
  });

  it('CA11.9 no ATENDIMENTO as ajudas do PESSOAL não aparecem; no PESSOAL aparecem', async () => {
    const f = TestBed.createComponent(HostPerfil);
    falso.status.set(status('ATENDIMENTO'));
    await bombear(f);
    expect(visiveis(f)).toEqual([...COMUNS].sort());
    falso.status.set(status('PESSOAL'));
    await bombear(f);
    expect(visiveis(f)).toEqual([...COMUNS, ...SO_PESSOAL].sort());
    // E somem se o perfil mudar (logout e login na outra instalação, mesma aba)
    falso.status.set(null);
    await bombear(f);
    expect(visiveis(f)).toEqual([...COMUNS].sort());
  });

  it('CA11.9 status em erro ou com perfil desconhecido: nada do PESSOAL aparece', async () => {
    const f = TestBed.createComponent(HostPerfil);
    falso.erro.set(true);
    await bombear(f);
    expect(visiveis(f)).toEqual([...COMUNS].sort());
    falso.status.set({ ...status(null), perfil: 'EMPRESA' as Qualquer });
    await bombear(f);
    expect(visiveis(f)).toEqual([...COMUNS].sort());
  });

  it('CA11.9 sem StatusService utilizável (sem HttpClient), as ajudas sem perfil continuam', async () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideSpartanHlm()] });
    const f = TestBed.createComponent(HostPerfil);
    await bombear(f);
    expect(visiveis(f)).toEqual([...COMUNS].sort());
  });

  it('CA11.9 o catálogo marca com perfil o que só existe num perfil', () => {
    // Agentes, Serviços e Custos não existem no ATENDIMENTO (spec 10): nenhuma entrada delas pode
    // estar marcada para o ATENDIMENTO, e o "Ver na documentação" delas só aponta para o guia pessoal.
    for (const c of CHAVES) {
      const e = ENTRADAS[c];
      if (/^(agentes|servicos|custos)\./.test(c)) {
        expect(e.perfil, c).not.toBe('ATENDIMENTO');
        if (e.nivel === 'como-funciona') expect(Object.keys(e.docs ?? {}), c).not.toContain('ATENDIMENTO');
      }
      if (/^(atendimento|sombra|aguardando)\./.test(c)) {
        expect(e.perfil, c).not.toBe('PESSOAL');
        if (e.nivel === 'como-funciona') expect(Object.keys(e.docs ?? {}), c).not.toContain('PESSOAL');
      }
    }
  });
});

// ==========================================================================================
describe('Spec 11: âncoras do "Ver na documentação"', () => {
  const GUIA: Record<PerfilInstalacao, string[]> = { PESSOAL: ['..', 'docs', 'guias', 'guia.md'], ATENDIMENTO: ['..', 'docs', 'guias', 'guia-atendimento.md'] };

  function titulos(md: string): string[] {
    return md
      .replace(/^﻿/, '')
      .split(/\r?\n/)
      .filter((l) => /^#{1,4} /.test(l))
      .map((l) => l.replace(/^#{1,4} /, '').trim());
  }

  const comDocs = CHAVES.flatMap((c) => {
    const e = ENTRADAS[c];
    if (e.nivel !== 'como-funciona' || !e.docs) return [];
    return (Object.entries(e.docs) as [PerfilInstalacao, string][]).map(([p, t]) => [c, p, t] as const);
  });

  it('há blocos com "Ver na documentação" nos dois perfis', () => {
    expect(comDocs.some(([, p]) => p === 'PESSOAL')).toBe(true);
    expect(comDocs.some(([, p]) => p === 'ATENDIMENTO')).toBe(true);
  });

  for (const [chave, perfil, titulo] of comDocs) {
    it(`${chave} (${perfil}) aponta para "${titulo}", um título que existe no guia do perfil`, async () => {
      const md = await lerDoRepo(...GUIA[perfil]);
      const ts = titulos(md);
      expect(ts).toContain(titulo);
      // E a âncora gerada bate com a de um único título (sem dois títulos com a mesma âncora)
      expect(ts.filter((t) => ancoraDoTitulo(t) === ancoraDoTitulo(titulo)).length).toBe(1);
    });
  }

  it('ancoraDoTitulo: acentos, pontuação e espaços', () => {
    expect(ancoraDoTitulo('Modos do número')).toBe('modos-do-numero');
    expect(ancoraDoTitulo('Memória: mensagens recentes, resumo e histórico antigo')).toBe(
      'memoria-mensagens-recentes-resumo-e-historico-antigo',
    );
    expect(ancoraDoTitulo('  Ação — çÃo!  ')).toBe('acao-cao');
    expect(ancoraDoTitulo('')).toBe('');
  });

  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as const) {
    it(`a Documentação (${perfil}) dá id a cada título citado e rola/foca o do fragmento`, async () => {
      const md = await lerDoRepo(...GUIA[perfil]);
      const alvos = comDocs.filter(([, p]) => p === perfil);
      for (const [, , titulo] of alvos) {
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({
          providers: [
            provideRouter([{ path: 'docs', component: DocsPage }]),
            provideHttpClient(),
            provideHttpClientTesting(),
            provideMarkdown(),
          ],
        });
        const http = TestBed.inject(HttpTestingController);
        const h = await RouterTestingHarness.create();
        const router = TestBed.inject(Router);
        void router.navigateByUrl(`/docs#${ancoraDoTitulo(titulo)}`);
        await bombear(h.fixture, 3);
        http.expectOne('/api/docs').flush(md);
        for (let i = 0; i < 30 && !document.getElementById(ancoraDoTitulo(titulo)); i++) {
          await bombear(h.fixture, 1);
        }
        const alvo = document.getElementById(ancoraDoTitulo(titulo));
        expect(alvo, titulo).not.toBeNull();
        expect(/^H[1-4]$/.test(alvo!.tagName)).toBe(true);
        expect(alvo!.textContent!.trim()).toBe(titulo);
        expect(document.activeElement).toBe(alvo);
        h.fixture.destroy();
      }
    });
  }
});
