// Fase 5 da migração: o Angular Material saiu por completo. Ataque: renderiza o App real (Shell,
// avisos e rotas de verdade) em todas as rotas, com menus e diálogos abertos, e procura qualquer
// rastro do Material no DOM (elemento mat-*, atributo mat*, classe mat-/mdc-); e confere que o
// package.json (e o lock) não tem mais @angular/material.
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import {
  Route,
  Router,
  provideRouter,
  withComponentInputBinding,
  withRouterConfig,
} from '@angular/router';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Agente, Conversa, Opcoes, Servico, Status } from './core/api';
import { authInterceptor } from './core/auth.interceptor';
import { StatusService } from './core/status.service';
import { routes } from './app.routes';
import { App } from './app';

async function semLazy(r: Route): Promise<Route> {
  const copia: Route = { ...r };
  if (r.loadComponent) {
    const c = await r.loadComponent();
    delete copia.loadComponent;
    copia.component = ((c as { default?: unknown }).default ?? c) as Route['component'];
  }
  if (r.children) copia.children = await Promise.all(r.children.map(semLazy));
  return copia;
}

const JID = '5511999990000-1600000000@g.us';

const OPCOES: Opcoes = {
  modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
  ferramentas: ['web_search'],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

const AGENTES: Agente[] = [
  {
    id: 1,
    nome: 'Assistente',
    system_prompt: 'p',
    modelo: 'claude-sonnet-5',
    ferramentas: [],
    ativo: true,
    criado_em: '',
    atualizado_em: '',
  },
];

const SERVICOS: Servico[] = [
  { id: 1, nome: 'Crm', webhook_url: 'http://crm', headers: { A: 'b' }, ativo: true, criado_em: '' },
];

const CONVERSAS: Conversa[] = [
  {
    id: 7,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid: JID,
    apelido: 'Família',
    tipo_jid: 'grupo',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Assistente',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
  },
  {
    id: 8,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid: '5521977770000@s.whatsapp.net',
    apelido: null,
    tipo_jid: 'individual',
    destino_tipo: null,
    destino_id: null,
    destino_nome: null,
    autorizada: false,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
  },
];

// Spec 10: os guards de perfil esperam o /api/status; aqui a instalação é a PESSOAL (menu
// completo e /agentes, /servicos abertos), que é o que este teste sempre renderizou.
class StatusFalso {
  readonly status = signal<Status | null>({
    evolution: { estado: 'open' },
    conversas: { total: 2, autorizadas: 1, pendentes: 1 },
    ultima_mensagem_em: null,
    perfil: 'PESSOAL',
  });
  readonly erro = signal(false);
  atualizar(): void {
    /* nada */
  }
}

let http: HttpTestingController;
let rotasResolvidas: Route[];

beforeAll(async () => {
  rotasResolvidas = await Promise.all(routes.map(semLazy));
});

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        rotasResolvidas,
        withComponentInputBinding(),
        withRouterConfig({ paramsInheritanceStrategy: 'always' }),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
  localStorage.clear();
});

function servir(r: TestRequest): void {
  const u = r.request.url;
  if (u === '/api/opcoes') return r.flush(OPCOES);
  if (u === '/api/agentes') return r.flush(AGENTES);
  if (u === '/api/agentes/1') return r.flush(AGENTES[0]);
  if (u === '/api/agentes/1/conversas') return r.flush([CONVERSAS[0]]);
  if (u === '/api/servicos') return r.flush(SERVICOS);
  if (u === '/api/servicos/1') return r.flush(SERVICOS[0]);
  if (u === '/api/conversas') return r.flush(CONVERSAS);
  if (u === '/api/docs') return r.flush('# Guia\n\nTexto do guia.');
  if (u === '/api/status') return r.flush({ evolution: 'open', pendentes: 1 });
  const m = /^\/api\/conversas\/([^/]+)(\/[a-z]+)?$/.exec(u);
  if (m) {
    const c = CONVERSAS.find((x) => String(x.id) === m[1]);
    if (m[2] === '/mensagens') return r.flush({ mensagens: [], proximo: null });
    if (m[2] === '/fatos') return r.flush([]);
    if (m[2] === '/perfil') return r.flush({ jid: m[1], conteudo_md: '# P', atualizado_em: null });
    if (c) return r.flush(c);
  }
  r.flush({ detail: 'desconhecida: ' + u }, { status: 404, statusText: 'x' });
}

async function bombear(h: ComponentFixture<App>, voltas = 10): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    app.tick();
    for (const r of http.match((x) => x.method === 'GET')) if (!r.cancelled) servir(r);
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
  app.tick();
}

// Qualquer rastro do Material: <mat-*>, atributos mat*/mat-* (matInput, mat-button...), classes
// mat-*/mdc-* e variáveis --mat-/--mdc- no style inline.
function rastrosMaterial(raiz: ParentNode): string[] {
  const achados: string[] = [];
  for (const el of Array.from(raiz.querySelectorAll('*'))) {
    const tag = el.tagName.toLowerCase();
    if (tag.startsWith('mat-')) achados.push(`<${tag}>`);
    for (const a of Array.from(el.attributes)) {
      if (/^(mat[A-Z-]|mat-|matinput|matbutton|matsuffix|matprefix|mattooltip)/i.test(a.name)) {
        achados.push(`<${tag} ${a.name}>`);
      }
    }
    const cls = el.getAttribute('class') ?? '';
    const m = cls.match(/(^|\s)(mat|mdc)-[\w-]+/g);
    if (m) achados.push(`<${tag} class="${m.join(' ').trim()}">`);
    const st = el.getAttribute('style') ?? '';
    if (/--(mat|mdc)-/.test(st)) achados.push(`<${tag} style=--mat>`);
  }
  return achados;
}

// As rotas da conversa vão pelo conversa.id (o jid com @ e hífen não entra mais na URL).
const JID_URL = String(CONVERSAS[0].id);
const ROTAS = [
  '/login',
  '/agentes',
  '/agentes/novo',
  '/agentes/1',
  '/conversas',
  `/conversas/${JID_URL}`,
  `/conversas/${JID_URL}/memoria/mensagens`,
  `/conversas/${JID_URL}/memoria/fatos`,
  `/conversas/${JID_URL}/memoria/perfil`,
  '/servicos',
  '/servicos/novo',
  '/servicos/1',
  '/docs',
];

describe('Fase 5: nenhum Angular Material no DOM', () => {
  it.each(ROTAS)('%s renderiza sem nenhum elemento, atributo ou classe do Material', async (rota) => {
    if (rota === '/login') localStorage.clear();
    const fixture = TestBed.createComponent(App);
    const h = fixture;
    void TestBed.inject(Router).navigateByUrl(rota);
    await bombear(h);
    fixture.detectChanges();
    await bombear(h, 2);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    // Garante que a página renderizou algo de verdade (senão o teste passaria em branco)
    expect(el.querySelector('router-outlet')).not.toBeNull();
    expect((el.textContent ?? '').trim().length, `conteúdo de ${rota}`).toBeGreaterThan(5);
    expect(decodeURIComponent(TestBed.inject(Router).url)).toBe(decodeURIComponent(rota));
    expect(rastrosMaterial(el)).toEqual([]);
    expect(rastrosMaterial(document.body)).toEqual([]);
  });

  it('menus ⋯ e diálogos (confirmação, nova conversa) também sem Material', async () => {
    const fixture = TestBed.createComponent(App);
    const h = fixture;
    const router = TestBed.inject(Router);
    const el = fixture.nativeElement as HTMLElement;
    // Spec 24a: Agentes e Serviços não têm menu; o Apagar fica no cartão Mais ações e abre a
    // Confirmacao (<dialog> nativo). O jsdom não implementa showModal/close: substituídos
    // no protótipo só neste teste e restaurados no fim.
    const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
    const originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
    const originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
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
    const apagarNoCartao = async (): Promise<boolean> => {
      fixture.detectChanges();
      await bombear(h, 3);
      const apagar = el.querySelector<HTMLButtonElement>('#agente-apagar, #servico-apagar, #conversa-apagar');
      if (!apagar) return false;
      apagar.click();
      fixture.detectChanges();
      await bombear(h, 3);
      const dialogo = document.querySelector('app-dialogo-confirmacao [role="alertdialog"]');
      expect(dialogo).not.toBeNull();
      expect(rastrosMaterial(document.body)).toEqual([]);
      Array.from(dialogo!.querySelectorAll<HTMLButtonElement>('button'))
        .find((b) => b.textContent?.trim() === 'Cancelar')!
        .click();
      fixture.detectChanges();
      await bombear(h, 3);
      expect(document.querySelector('app-dialogo-confirmacao')).toBeNull();
      return true;
    };
    const abrirMenuEApagar = async () => {
      if (await apagarNoCartao()) return;
      fixture.detectChanges();
      await bombear(h, 3);
      const gatilho = el.querySelector<HTMLButtonElement>('button[aria-label="Mais ações"]');
      expect(gatilho).not.toBeNull();
      gatilho!.click();
      fixture.detectChanges();
      await bombear(h, 3);
      expect(document.querySelectorAll('[data-slot="dropdown-menu-item"]').length).toBeGreaterThan(0);
      expect(rastrosMaterial(document.body)).toEqual([]);
      const apagar = Array.from(
        document.querySelectorAll<HTMLElement>('[data-slot="dropdown-menu-item"]'),
      ).find((i) => i.textContent?.includes('Apagar'));
      apagar?.click();
      fixture.detectChanges();
      await bombear(h, 3);
      expect(rastrosMaterial(document.body)).toEqual([]);
      document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
    };
    try {
      for (const rota of ['/agentes/1', '/servicos/1', `/conversas/${JID_URL}`]) {
        void router.navigateByUrl(rota);
        await bombear(h);
        await abrirMenuEApagar();
      }
      // Spec 24b: a Nova conversa abre na JanelaModal (<dialog> nativo), ainda com o showModal falso.
      void router.navigateByUrl('/conversas');
      await bombear(h);
      fixture.detectChanges();
      const nova = Array.from(el.querySelectorAll<HTMLElement>('button, a')).find(
        (b) => b.textContent?.trim() === 'Nova conversa',
      );
      expect(nova).toBeDefined();
      nova!.click();
      fixture.detectChanges();
      await bombear(h, 3);
      expect(document.querySelector('[role="dialog"], [role="alertdialog"]')).not.toBeNull();
      expect(rastrosMaterial(document.body)).toEqual([]);
      document.querySelector('app-janela-modal')?.remove();
    } finally {
      if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
      else delete proto['showModal'];
      if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
      else delete proto['close'];
    }
  });
});

describe('Fase 5: dependências sem Angular Material', () => {
  // Lido do disco em tempo de execução (vitest roda em Node), para testar o arquivo de verdade.
  async function lerJson(nome: string): Promise<Record<string, unknown>> {
    const modFs = 'node:fs';
    const modPath = 'node:path';
    const fs = (await import(/* @vite-ignore */ modFs)) as {
      readFileSync(p: string, enc: string): string;
      existsSync(p: string): boolean;
    };
    const path = (await import(/* @vite-ignore */ modPath)) as {
      resolve(...p: string[]): string;
    };
    const proc = (globalThis as unknown as { process: { cwd(): string } }).process;
    let dir = proc.cwd();
    // Sobe até achar o frontend/ (o cwd pode ser o repo ou o próprio frontend)
    const candidatos = [path.resolve(dir, nome), path.resolve(dir, 'frontend', nome)];
    const achado = candidatos.find((c) => fs.existsSync(c) && fs.readFileSync(c, 'utf8').includes('"@angular/core"'));
    if (!achado) throw new Error(`${nome} não encontrado a partir de ${dir}`);
    dir = achado;
    return JSON.parse(fs.readFileSync(dir, 'utf8')) as Record<string, unknown>;
  }

  it('package.json não lista @angular/material em nenhuma seção', async () => {
    const pkg = await lerJson('package.json');
    for (const secao of [
      'dependencies',
      'devDependencies',
      'peerDependencies',
      'optionalDependencies',
      'overrides',
    ]) {
      const deps = (pkg[secao] ?? {}) as Record<string, string>;
      expect(Object.keys(deps).filter((d) => d.startsWith('@angular/material')), secao).toEqual([]);
    }
    expect(JSON.stringify(pkg)).not.toContain('@angular/material');
    // O CDK fica (o spartan depende dele)
    expect((pkg['dependencies'] as Record<string, string>)['@angular/cdk']).toBeDefined();
  });

  it('package-lock.json não instala @angular/material', async () => {
    const lock = await lerJson('package-lock.json');
    const pacotes = (lock['packages'] ?? {}) as Record<string, Record<string, unknown>>;
    const raiz = pacotes[''] ?? {};
    for (const secao of ['dependencies', 'devDependencies']) {
      expect(Object.keys((raiz[secao] ?? {}) as object), secao).not.toContain('@angular/material');
    }
    expect(Object.keys(pacotes).filter((p) => p.endsWith('node_modules/@angular/material'))).toEqual(
      [],
    );
  });
});
