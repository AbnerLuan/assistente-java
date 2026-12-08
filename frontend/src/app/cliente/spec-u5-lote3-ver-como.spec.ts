// Spec U5 lote 3 (CAU5.6.7, CAU5.8.2 a CAU5.8.4): o casco do cliente dentro do "ver como". Componentes reais, API simulada, só dados sintéticos.
// Conferem-se: a tela de encerrado no tema guardado e com o "Voltar à ficha do cliente"; o menu do nome sem "Sair" (desktop e "Mais" do celular); o nome do topo e Minha conta com o responsável
// dos dados cadastrais (e não o "Administrador" do /api/eu); a edição dos dados cadastrais segue bloqueada, com o motivo no lugar do botão.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService, NAVEGAR_PARA_FORA } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { estabilizar, master, texto } from '../test/spec40';
import { ContaPage } from './conta.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class Vazio {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const CHAVE_ACESSO = 'assistente.acesso';
const FIM = Math.floor(Date.now() / 1000) + 3600;

function jwt(): string {
  const corpo = btoa(JSON.stringify({ sub: 'e:1', exp: FIM, acs: 7 })).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  return `e30.${corpo}.assinatura`;
}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  ver_como: { modo: 'ver' },
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'conta'],
};

const DADOS = {
  versao: 1,
  atualizado_em: '2026-10-10T10:00:00',
  completo: true,
  somente_leitura: true,
  faltando: [],
  dados: {
    tipo_pessoa: 'fisica',
    nome_do_negocio: 'Clínica Exemplo',
    responsavel_nome: 'Helena Responsável',
    responsavel_email: 'helena@exemplo.test',
    responsavel_papel: 'dono',
    responsavel_telefone: '11900000000',
  },
};

let http: HttpTestingController;
let navegou: string[];

function simularLargura(pixels: number): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({ matches: pixels <= 44.999 * 16, media, addEventListener: () => undefined, removeEventListener: () => undefined }),
  });
}

function preparar(pixels = 1280): void {
  localStorage.clear();
  sessionStorage.clear();
  document.documentElement.removeAttribute('data-tema');
  navegou = [];
  simularLargura(pixels);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
      { provide: NAVEGAR_PARA_FORA, useValue: (url: string) => navegou.push(url) },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function abrirShell(): Promise<{ f: ComponentFixture<unknown>; el: HTMLElement }> {
  const f = TestBed.createComponent(ShellDoCliente);
  f.detectChanges();
  await estabilizar(f);
  return { f, el: f.nativeElement as HTMLElement };
}

afterEach(() => {
  sessionStorage.clear();
  document.documentElement.removeAttribute('data-tema');
  Reflect.deleteProperty(navigator, 'locks');
});

describe('CAU5.6.7 a tela de acesso encerrado usa o tema do cliente e leva de volta à ficha', () => {
  function recarregadoEncerrado(): void {
    preparar();
    sessionStorage.setItem(CHAVE_ACESSO, JSON.stringify({ encerrado: true, cliente_id: 7, tema: 'deu-retorno-escuro' }));
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
  }

  it('mostra "Acesso encerrado" no tema guardado, sem pedir nada ao servidor, com o botão "Voltar à ficha do cliente"', async () => {
    recarregadoEncerrado();
    const { el } = await abrirShell();
    expect(document.documentElement.getAttribute('data-tema')).toBe('deu-retorno-escuro');
    const tela = el.querySelector('[data-acesso-encerrado]')!;
    expect(texto(tela)).toContain('Acesso encerrado');
    expect(texto(el.querySelector('[data-voltar-a-ficha]'))).toBe('Voltar à ficha do cliente');
    expect(el.querySelector('router-outlet')).toBeNull();
    http.expectNone((r) => r.url.startsWith('/api/'));
  });

  it('o botão apaga o que a aba guardava e leva esta aba à ficha do cliente (/equipe/clientes/:id)', async () => {
    recarregadoEncerrado();
    const { f, el } = await abrirShell();
    el.querySelector<HTMLButtonElement>('[data-voltar-a-ficha]')!.click();
    await estabilizar(f);
    expect(navegou).toHaveLength(1);
    expect(navegou[0]).toMatch(/\/equipe\/clientes\/7$/);
    expect(sessionStorage.getItem(CHAVE_ACESSO)).toBeNull();
    expect(TestBed.inject(AuthService).emModoAcesso()).toBe(false);
  });

  it('sem o cliente guardado o botão leva à lista de clientes', async () => {
    preparar();
    sessionStorage.setItem(CHAVE_ACESSO, JSON.stringify({ encerrado: true, cliente_id: null, tema: null }));
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
    const { el } = await abrirShell();
    expect(document.documentElement.getAttribute('data-tema')).toBe('deu-retorno');
    el.querySelector<HTMLButtonElement>('[data-voltar-a-ficha]')!.click();
    expect(navegou[0]).toMatch(/\/equipe\/clientes$/);
  });
});

describe('CAU5.6.8 o tema guardado só muda com o tema que veio da identidade', () => {
  const guardar = () => JSON.parse(sessionStorage.getItem(CHAVE_ACESSO) ?? '{}') as Record<string, unknown>;
  function recarregadoComAcesso(): void {
    preparar();
    sessionStorage.setItem(CHAVE_ACESSO, JSON.stringify({ token: jwt(), cliente_id: 7, modo: 'ver', expira_em: new Date(FIM * 1000).toISOString(), tema: 'deu-retorno-escuro' }));
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
  }

  it('a leitura da identidade falha (401): o tema na tela e o guardado continuam os do cliente, nunca o padrão', async () => {
    recarregadoComAcesso();
    const { f } = await abrirShell();
    expect(document.documentElement.getAttribute('data-tema')).toBe('deu-retorno-escuro');
    http.expectOne('/api/cliente/identidade').flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    for (const r of http.match((x) => x.url.startsWith('/api/'))) r.flush({});
    await estabilizar(f);
    expect(document.documentElement.getAttribute('data-tema')).toBe('deu-retorno-escuro');
    expect(guardar()['tema']).toBe('deu-retorno-escuro');
  });

  it('a identidade responde com o tema do cliente: ele é aplicado e guardado', async () => {
    recarregadoComAcesso();
    const { f } = await abrirShell();
    http.expectOne('/api/cliente/identidade').flush({ nome: 'x', nome_exibicao: null, tem_logo: false, tema: 'otimiza' });
    for (const r of http.match((x) => x.url.startsWith('/api/'))) r.flush({});
    await estabilizar(f);
    expect(document.documentElement.getAttribute('data-tema')).toBe('otimiza');
    expect(guardar()['tema']).toBe('otimiza');
  });
});

describe('CAU5.8.2 o menu do nome, dentro do "ver como", não tem "Sair"', () => {
  async function comAcesso(pixels: number): Promise<HTMLElement> {
    preparar(pixels);
    TestBed.inject(AuthService).entrarComAcesso(jwt(), { clienteId: 7 });
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
    TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
    const { f, el } = await abrirShell();
    for (const r of http.match((x) => x.url.startsWith('/api/'))) r.flush(r.request.url === '/api/conta/dados-cadastrais' ? DADOS : {});
    await estabilizar(f);
    return el;
  }

  it('no desktop o menu do nome só tem "Minha conta"', async () => {
    const el = await comAcesso(1280);
    el.querySelector<HTMLButtonElement>('[data-pessoa]')!.click();
    TestBed.inject(AuthService);
    await estabilizar();
    const menu = el.querySelector('[data-pessoa-menu]')!;
    expect(menu.querySelector('[data-pessoa-item="conta"]')).not.toBeNull();
    expect(menu.querySelector('[data-pessoa-item="sair"]')).toBeNull();
    expect(texto(menu)).not.toContain('Sair');
  });

  it('no celular o "Mais" não tem "Sair"', async () => {
    const el = await comAcesso(390);
    el.querySelector<HTMLButtonElement>('[data-item="mais"]')!.click();
    await estabilizar();
    expect(el.querySelector('[data-mais]')).not.toBeNull();
    expect(el.querySelector('[data-item="sair"]')).toBeNull();
  });

  it('fora do "ver como" o "Sair" continua no menu do nome', async () => {
    preparar(1280);
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.inject(PainelDoClienteService).painel.set({ ...PAINEL, ver_como: null });
    const { el } = await abrirShell();
    el.querySelector<HTMLButtonElement>('[data-pessoa]')!.click();
    await estabilizar();
    expect(el.querySelector('[data-pessoa-item="sair"]')).not.toBeNull();
  });
});

describe('CAU5.8.3 e CAU5.8.4 o responsável da conta no topo e em Minha conta; a edição segue bloqueada', () => {
  it('o topo mostra o nome do responsável dos dados cadastrais, não o "Administrador" do /api/eu', async () => {
    preparar(1280);
    TestBed.inject(AuthService).entrarComAcesso(jwt(), { clienteId: 7 });
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
    TestBed.inject(EuService).eu.set({ ...master('ATENDIMENTO'), nome: 'Administrador' });
    const { f, el } = await abrirShell();
    http.expectOne('/api/conta/dados-cadastrais').flush(DADOS);
    for (const r of http.match((x) => x.url.startsWith('/api/'))) r.flush({});
    await estabilizar(f);
    expect(texto(el.querySelector('[data-pessoa-nome]'))).toBe('Helena Responsável');
    expect(texto(el)).not.toContain('Administrador');
  });

  async function abrirConta(): Promise<HTMLElement> {
    preparar(1280);
    TestBed.inject(AuthService).entrarComAcesso(jwt(), { clienteId: 7 });
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
    TestBed.inject(EuService).eu.set({ ...master('ATENDIMENTO'), nome: 'Administrador', login: 'admin@deuretorno.test' });
    const f = TestBed.createComponent(ContaPage);
    f.detectChanges();
    await estabilizar(f);
    http.expectOne('/api/conta/dados-cadastrais').flush(DADOS);
    for (const r of http.match((x) => x.url.startsWith('/api/'))) r.flush(/termos|aceites/.test(r.request.url) ? [] : {});
    await estabilizar(f);
    return f.nativeElement as HTMLElement;
  }

  it('"Seus dados" mostra o nome e o e-mail do responsável', async () => {
    const el = await abrirConta();
    expect(texto(el.querySelector('[data-responsavel-nome]'))).toBe('Helena Responsável');
    expect(texto(el.querySelector('[data-responsavel-email]'))).toContain('helena@exemplo.test');
    expect(texto(el.querySelector('[data-quem]'))).not.toContain('Administrador');
    expect(texto(el.querySelector('[data-quem]'))).not.toContain('admin@deuretorno.test');
    // o formulário do nome e a troca de senha não existem no "ver como"
    expect(el.querySelector('[data-nome]')).toBeNull();
    expect(el.querySelector('[data-abrir-senha]')).toBeNull();
  });

  it('os blocos dos dados cadastrais não têm "Editar" e dizem o motivo', async () => {
    const el = await abrirConta();
    expect(el.querySelector('[data-editar]')).toBeNull();
    const motivos = el.querySelectorAll('[data-sem-edicao]');
    expect(motivos.length).toBe(3);
    for (const m of Array.from(motivos)) expect(texto(m)).toBe('Para editar pela equipe, use os dados cadastrais na ficha');
  });
});
