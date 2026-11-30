// Spec Suporte, S3 (CAS.12 a CAS.14) e spec U5 lote 3 (CAU5.6.x, CAU5.8.x): a aba do "ver como" e a faixa fixa. API simulada (HttpTestingController); relógio falso; só dados sintéticos.
import { Component, computed } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AcessoPage } from '../../acesso/acesso.page';
import { authInterceptor } from '../../core/auth.interceptor';
import { AuthService } from '../../core/auth.service';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { FaixaVerComo } from './faixa-ver-como';

@Component({ template: 'painel' })
class Vazio {}

const CHAVE_TOKEN = 'assistente.token';
const CHAVE_ACESSO = 'assistente.acesso';

const guardado = () => JSON.parse(sessionStorage.getItem(CHAVE_ACESSO) ?? 'null') as Record<string, unknown> | null;

// Web Locks falso: guarda os nomes presos; com ifAvailable e o nome preso, a função recebe null (como no navegador)
function travasFalsas(presas: string[] = []): { presas: Set<string> } {
  const preso = new Set(presas);
  Object.defineProperty(navigator, 'locks', {
    configurable: true,
    value: {
      request: async (nome: string, _o: unknown, f: (t: unknown) => Promise<void> | void) => {
        if (preso.has(nome)) return f(null);
        preso.add(nome);
        try {
          return await f({ name: nome });
        } finally {
          preso.delete(nome);
        }
      },
    },
  });
  return { presas: preso };
}
// Daqui a uma hora (o painel descarta token já vencido)
const EXPIRA = new Date(Math.floor(Date.now() / 1000) * 1000 + 3_600_000).toISOString();

// Um JWT de acesso como o servidor emite (a assinatura é dele): o painel só lê o exp.
function jwt(expSegundos: number, acs = 7): string {
  const corpo = btoa(JSON.stringify({ sub: 'e:1', exp: expSegundos, acs }))
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/, '');
  return `e30.${corpo}.assinatura`;
}

let http: HttpTestingController;
const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function configurar(fragmento = ''): void {
  localStorage.clear();
  sessionStorage.clear();
  window.history.replaceState(null, '', `/acesso${fragmento}`);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'acesso', component: AcessoPage },
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function configurarSemLimpar(): void {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function faixa(
  modo: 'ver' | 'editar' = 'ver',
  token = jwt(Math.floor(Date.parse(EXPIRA) / 1000)),
) {
  TestBed.inject(AuthService).entrarComAcesso(token);
  const f = TestBed.createComponent(FaixaVerComo);
  await estabilizar(f);
  http.expectOne('/api/equipe/acesso-atual').flush({
    acesso_id: 7,
    cliente_id: 1,
    cliente_nome: 'Clínica Exemplo',
    modo,
    expira_em: EXPIRA,
  });
  await estabilizar(f);
  return f;
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
  sessionStorage.clear();
  Reflect.deleteProperty(navigator, 'locks');
});

describe('CAS.12 e CAU5.6.1 a aba lê o token do fragmento e o guarda só na memória e na sessionStorage dela', () => {
  it('apaga o fragmento do endereço, não grava em storage e entra no painel do cliente', async () => {
    const TOKEN = jwt(Math.floor(Date.now() / 1000) + 3600);
    configurar(`#acesso=${TOKEN}&cliente=7`);
    const f = TestBed.createComponent(AcessoPage);
    await estabilizar(f);
    expect(window.location.hash).toBe('');
    expect(window.location.href).not.toContain(TOKEN);
    expect(window.history.state).toBeNull();
    expect(localStorage.length).toBe(0);
    // U6: o acesso fica só na sessionStorage desta aba (o F5 continua nele), com o cliente do fragmento; nunca na localStorage
    expect(guardado()).toMatchObject({ token: TOKEN, cliente_id: 7, modo: 'ver' });
    expect(JSON.stringify({ ...localStorage })).not.toContain(TOKEN);
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBe(TOKEN);
    expect(auth.emModoAcesso()).toBe(true);
    expect(TestBed.inject(Router).url).toBe('/cliente');
    http.expectNone(() => true);
  });

  it('sem token no fragmento mostra o erro e não abre sessão', async () => {
    configurar('');
    const f = TestBed.createComponent(AcessoPage);
    await estabilizar(f);
    expect(el(f).querySelector('[data-erro]')).not.toBeNull();
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.length).toBe(0);
  });

  it('a faixa mostra o nome do cliente, "só leitura" e a hora de expiração vindas de GET /api/equipe/acesso-atual', async () => {
    configurar();
    const f = await faixa();
    const hora = new Date(EXPIRA).toLocaleTimeString('pt-BR', {
      hour: '2-digit',
      minute: '2-digit',
    });
    const t = texto(el(f).querySelector('[data-texto]'));
    expect(t).toContain('Clínica Exemplo');
    expect(t).toContain('só leitura');
    expect(t).toContain(`encerra às ${hora}`);
    expect(el(f).querySelector('.faixa--editar')).toBeNull();
    expect(localStorage.length).toBe(0);
    // o que a faixa leu do servidor vai para a sessionStorage (o F5 e a tela de encerrado usam)
    expect(guardado()).toMatchObject({ cliente_id: 1, modo: 'ver', expira_em: EXPIRA });
  });

  it('o token do acesso nunca vai para a localStorage nem para a URL, mesmo depois de trocar; a sessionStorage leva o novo', async () => {
    configurar();
    await faixa();
    const NOVO = jwt(Math.floor(Date.now() / 1000) + 600, 8);
    TestBed.inject(AuthService).trocarTokenDeAcesso(NOVO, { modo: 'editar' });
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
    expect(localStorage.length).toBe(0);
    expect(window.location.href).not.toContain(NOVO);
    expect(guardado()).toMatchObject({ token: NOVO, cliente_id: 1, modo: 'editar' });
  });
});

describe('CAU5.6.2 a 5.6.6 F5 na aba do "ver como"', () => {
  const FIM = Math.floor(Date.now() / 1000) + 3600;
  const gravar = (extra: Record<string, unknown> = {}) =>
    sessionStorage.setItem(
      CHAVE_ACESSO,
      JSON.stringify({ token: jwt(FIM), cliente_id: 7, modo: 'editar', expira_em: new Date(FIM * 1000).toISOString(), tema: 'deu-retorno-escuro', ...extra }),
    );

  it('recarregada com o acesso ainda válido, a aba segue no acesso (mesmo token, modo e hora) e não usa a sessão do membro da localStorage', async () => {
    configurar();
    travasFalsas();
    gravar();
    localStorage.setItem(CHAVE_TOKEN, 'sessao-da-equipe');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBe(jwt(FIM));
    expect(auth.emModoAcesso()).toBe(true);
    expect(auth.acessoEncerrado()).toBe(false);
    expect(auth.clienteDoAcesso()).toBe(7);
    expect(auth.temaDoAcesso()).toBe('deu-retorno-escuro');
    const f = TestBed.createComponent(FaixaVerComo);
    await estabilizar(f);
    http.expectOne('/api/equipe/acesso-atual').flush({
      acesso_id: 7,
      cliente_id: 7,
      cliente_nome: 'Clínica Exemplo',
      modo: 'editar',
      expira_em: new Date(FIM * 1000).toISOString(),
    });
    await estabilizar(f);
    const hora = new Date(FIM * 1000).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
    expect(texto(el(f).querySelector('[data-texto]'))).toContain('modo edição');
    expect(texto(el(f).querySelector('[data-texto]'))).toContain(`encerra às ${hora}`);
    expect(el(f).querySelector('.faixa--editar')).not.toBeNull();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-da-equipe');
  });

  it('com o acesso já vencido ao recarregar, a aba mostra "Acesso encerrado", apaga o token e guarda só o cliente e o tema', async () => {
    configurar();
    const vencido = Math.floor(Date.now() / 1000) - 60;
    gravar({ token: jwt(vencido), expira_em: new Date(vencido * 1000).toISOString() });
    localStorage.setItem(CHAVE_TOKEN, 'sessao-da-equipe');
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBeNull();
    expect(auth.emModoAcesso()).toBe(true);
    expect(auth.acessoEncerrado()).toBe(true);
    const f = TestBed.createComponent(FaixaVerComo);
    await estabilizar(f);
    http.expectNone(() => true);
    expect(texto(el(f))).toContain('Acesso encerrado');
    expect(guardado()).toEqual({ encerrado: true, cliente_id: 7, tema: 'deu-retorno-escuro' });
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-da-equipe');
  });

  it('depois de "Encerrar", recarregar de novo mostra a tela de encerrado (a chave não guarda mais token)', async () => {
    configurar();
    travasFalsas();
    const f = await faixa();
    vi.spyOn(window, 'close').mockImplementation(() => undefined);
    el(f).querySelector<HTMLButtonElement>('[data-acao="encerrar"]')!.click();
    http.expectOne('/api/equipe/acesso-atual').flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(guardado()).toMatchObject({ encerrado: true, cliente_id: 1 });
    expect(JSON.stringify(guardado())).not.toContain('"token"');
    // a "recarga": outro AuthService lendo a mesma sessionStorage
    TestBed.resetTestingModule();
    configurarSemLimpar();
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBeNull();
    expect(auth.acessoEncerrado()).toBe(true);
    expect(auth.emModoAcesso()).toBe(true);
  });

  it('"Duplicar aba" copia a sessionStorage, mas a aba que não consegue a trava do acesso descarta o que herdou e mostra encerrado (sem fechar o acesso da original)', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    configurar();
    travasFalsas(['acesso-7']);
    gravar();
    const auth = TestBed.inject(AuthService);
    // até a trava responder a aba é a que recarregou (o F5 solta a trava velha um instante depois)
    expect(auth.acessoEncerrado()).toBe(false);
    await vi.advanceTimersByTimeAsync(6000);
    expect(auth.acessoEncerrado()).toBe(true);
    expect(auth.token()).toBeNull();
    expect(JSON.stringify(guardado())).not.toContain('"token"');
    // nada foi pedido ao servidor: o acesso é da aba original
    http.expectNone(() => true);
  });

  it('a aba que consegue a trava (recarga: a antiga já soltou) segue no acesso', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    configurar();
    const { presas } = travasFalsas();
    gravar();
    const auth = TestBed.inject(AuthService);
    await vi.advanceTimersByTimeAsync(6000);
    expect(auth.acessoEncerrado()).toBe(false);
    expect(auth.token()).toBe(jwt(FIM));
    expect(presas.has('acesso-7')).toBe(true);
  });

  it('chave ilegível na sessionStorage é apagada e a aba segue como painel comum', async () => {
    configurar();
    sessionStorage.setItem(CHAVE_ACESSO, '{nao e json');
    const auth = TestBed.inject(AuthService);
    expect(auth.emModoAcesso()).toBe(false);
    expect(sessionStorage.getItem(CHAVE_ACESSO)).toBeNull();
  });

  it('sair da aba de acesso (limpar) apaga a chave e não apaga a sessão do membro', async () => {
    configurar();
    localStorage.setItem(CHAVE_TOKEN, 'sessao-da-equipe');
    const auth = TestBed.inject(AuthService);
    auth.entrarComAcesso(jwt(Math.floor(Date.now() / 1000) + 600));
    expect(guardado()).not.toBeNull();
    auth.limpar();
    expect(sessionStorage.getItem(CHAVE_ACESSO)).toBeNull();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-da-equipe');
  });
});

describe('CAU5.6.4 a janela da trava e o silêncio da cópia', () => {
  const FIM = Math.floor(Date.now() / 1000) + 3600;
  const gravar = () =>
    sessionStorage.setItem(CHAVE_ACESSO, JSON.stringify({ token: jwt(FIM), cliente_id: 7, modo: 'ver', expira_em: new Date(FIM * 1000).toISOString(), tema: null }));

  it('recarregar (F5) a mesma aba: a trava velha demora a soltar, e a aba espera a janela maior sem se derrubar', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    configurar();
    vi.spyOn(performance, 'getEntriesByType').mockReturnValue([{ type: 'reload' }] as unknown as PerformanceEntryList);
    const { presas } = travasFalsas(['acesso-7']);
    gravar();
    const auth = TestBed.inject(AuthService);
    await vi.advanceTimersByTimeAsync(6000);
    expect(auth.acessoEncerrado()).toBe(false);
    // a trava velha soltou depois de 6 s: a aba a pega e segue no acesso
    presas.delete('acesso-7');
    await vi.advanceTimersByTimeAsync(1000);
    expect(auth.acessoEncerrado()).toBe(false);
    expect(presas.has('acesso-7')).toBe(true);
    expect(auth.token()).toBe(jwt(FIM));
  });

  it('sem soltar nunca, até a janela maior de um recarregar acaba descartando a cópia', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    configurar();
    vi.spyOn(performance, 'getEntriesByType').mockReturnValue([{ type: 'reload' }] as unknown as PerformanceEntryList);
    travasFalsas(['acesso-7']);
    gravar();
    const auth = TestBed.inject(AuthService);
    await vi.advanceTimersByTimeAsync(11_000);
    expect(auth.acessoEncerrado()).toBe(true);
  });

  it('enquanto a aba não sabe se é cópia, nenhum pedido sai com o token; sendo cópia, o pedido nunca sai', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    configurar();
    travasFalsas(['acesso-7']);
    gravar();
    const auth = TestBed.inject(AuthService);
    let resultado: unknown = 'pendente';
    TestBed.inject(HttpClient)
      .get('/api/cliente/painel')
      .subscribe({ next: () => (resultado = 'ok'), error: (e: unknown) => (resultado = e) });
    await vi.advanceTimersByTimeAsync(1000);
    http.expectNone('/api/cliente/painel');
    expect(resultado).toBe('pendente');
    await vi.advanceTimersByTimeAsync(5000);
    expect(auth.acessoEncerrado()).toBe(true);
    http.expectNone('/api/cliente/painel');
    expect(resultado).toMatchObject({ status: 0 });
  });

  it('sendo a dona (trava livre), o pedido segurado sai logo, com o token', async () => {
    configurar();
    travasFalsas();
    gravar();
    TestBed.inject(AuthService);
    TestBed.inject(HttpClient).get('/api/cliente/painel').subscribe({ error: () => undefined });
    await new Promise((r) => setTimeout(r, 0));
    const pedido = http.expectOne('/api/cliente/painel');
    expect(pedido.request.headers.get('Authorization')).toBe(`Bearer ${jwt(FIM)}`);
  });
});

describe('U8 o signal do modo acesso e o Esc durante o envio', () => {
  it('emModoAcesso() é reativo (um computed passa a vê-lo ao entrar e ao esquecer o acesso)', () => {
    configurar();
    const auth = TestBed.inject(AuthService);
    const visto = TestBed.runInInjectionContext(() => computed(() => auth.emModoAcesso()));
    expect(visto()).toBe(false);
    auth.entrarComAcesso(jwt(Math.floor(Date.now() / 1000) + 600));
    expect(visto()).toBe(true);
    auth.esquecerAcesso();
    expect(visto()).toBe(false);
  });

  it('com o pedido de "Passar a editar" em voo, o Esc (cancel) não fecha a janela nem limpa o motivo', async () => {
    configurar();
    const f = await faixa();
    el(f).querySelector<HTMLButtonElement>('[data-acao="editar"]')!.click();
    await estabilizar(f);
    const campo = el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    campo.value = 'ajustar o modelo';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(f);
    el(f).querySelector<HTMLButtonElement>('[data-acao="confirmar-edicao"]')!.click();
    const pedido = http.expectOne('/api/equipe/acesso-atual/editar');
    el(f).querySelector('dialog')!.dispatchEvent(new Event('cancel', { cancelable: true }));
    await estabilizar(f);
    expect(el(f).querySelector('dialog')!.hasAttribute('open')).toBe(true);
    expect(el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!.value).toBe('ajustar o modelo');
    pedido.flush({ token: jwt(Math.floor(Date.parse(EXPIRA) / 1000), 8), expira_em: EXPIRA, cliente_id: 1, modo: 'editar' });
  });
});

describe('CAU5.8.5 sair() no "ver como" encerra o acesso no servidor antes de limpar', () => {
  it('manda DELETE /api/equipe/acesso-atual e, respondido, a aba mostra "Acesso encerrado" sem ir ao login', async () => {
    configurar();
    const auth = TestBed.inject(AuthService);
    auth.entrarComAcesso(jwt(Math.floor(Date.now() / 1000) + 600));
    auth.sair();
    const pedido = http.expectOne('/api/equipe/acesso-atual');
    expect(pedido.request.method).toBe('DELETE');
    expect(pedido.request.headers.get('Authorization')).toContain('Bearer ');
    // enquanto o servidor não responde, o acesso ainda vale
    expect(auth.acessoEncerrado()).toBe(false);
    pedido.flush(null, { status: 204, statusText: 'No Content' });
    expect(auth.acessoEncerrado()).toBe(true);
    expect(auth.token()).toBeNull();
    expect(TestBed.inject(Router).url).not.toContain('/login');
    expect(JSON.stringify(guardado())).not.toContain('"token"');
  });

  it('se o servidor falha ao encerrar, a aba encerra do mesmo jeito (o acesso vence sozinho)', async () => {
    configurar();
    const auth = TestBed.inject(AuthService);
    auth.entrarComAcesso(jwt(Math.floor(Date.now() / 1000) + 600));
    auth.sair();
    http.expectOne('/api/equipe/acesso-atual').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    expect(auth.acessoEncerrado()).toBe(true);
  });

  it('fora do "ver como", sair() continua só limpando a sessão e indo ao login', async () => {
    configurar();
    localStorage.setItem(CHAVE_TOKEN, 'sessao-da-equipe');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    const auth = TestBed.inject(AuthService);
    auth.sair();
    http.expectNone('/api/equipe/acesso-atual');
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
  });
});

describe('CAS.13 e CAU5.8.1 passar a editar, com motivo, numa janela sobreposta', () => {
  const botaoEditar = (f: ComponentFixture<unknown>) =>
    el(f).querySelector<HTMLButtonElement>('[data-acao="editar"]')!;
  const janela = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLDialogElement>('dialog[data-dialogo="editar"]')!;
  const janelaAberta = (f: ComponentFixture<unknown>) => janela(f).hasAttribute('open') && !!el(f).querySelector('[data-motivo]');
  const confirmar = (f: ComponentFixture<unknown>) =>
    el(f).querySelector<HTMLButtonElement>('[data-acao="confirmar-edicao"]')!;

  async function digitar(f: ComponentFixture<unknown>, valor: string): Promise<void> {
    const campo = el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    await estabilizar(f);
  }

  it('sem motivo (ou com menos de 3 caracteres) o botão não envia nada', async () => {
    configurar();
    const f = await faixa();
    botaoEditar(f).click();
    await estabilizar(f);
    expect(janelaAberta(f)).toBe(true);
    for (const motivo of ['', '  ', 'ab', ' a ']) {
      await digitar(f, motivo);
      expect(confirmar(f).disabled).toBe(true);
      confirmar(f).click();
    }
    http.expectNone('/api/equipe/acesso-atual/editar');
  });

  it('com motivo troca o token por o do acesso editar, em memória, e a faixa fica laranja', async () => {
    configurar();
    const f = await faixa();
    const NOVO = jwt(Math.floor(Date.parse(EXPIRA) / 1000), 8);
    botaoEditar(f).click();
    await estabilizar(f);
    await digitar(f, '  ajustar o modelo da clinica  ');
    expect(confirmar(f).disabled).toBe(false);
    confirmar(f).click();
    const pedido = http.expectOne('/api/equipe/acesso-atual/editar');
    expect(pedido.request.method).toBe('POST');
    expect(pedido.request.body).toEqual({ motivo: 'ajustar o modelo da clinica' });
    pedido.flush({ token: NOVO, expira_em: EXPIRA, cliente_id: 1, modo: 'editar' });
    await estabilizar(f);
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBe(NOVO);
    expect(localStorage.length).toBe(0);
    // o painel e a faixa se relêem com o acesso novo
    http.expectOne('/api/cliente/painel').flush({});
    http.expectOne('/api/equipe/acesso-atual').flush({
      acesso_id: 8,
      cliente_id: 1,
      cliente_nome: 'Clínica Exemplo',
      modo: 'editar',
      expira_em: EXPIRA,
    });
    await estabilizar(f);
    expect(el(f).querySelector('.faixa--editar')).not.toBeNull();
    expect(texto(el(f).querySelector('[data-texto]'))).toContain('modo edição');
    expect(el(f).querySelector('[data-acao="editar"]')).toBeNull();
    expect(janela(f).hasAttribute('open')).toBe(false);
    // o acesso novo (editar) e a hora ficam na sessionStorage: o F5 continua em edição
    expect(guardado()).toMatchObject({ token: NOVO, modo: 'editar', cliente_id: 1 });
  });

  it('a janela abre com o campo do motivo visível (classe otz-campo__controle) e com o foco nele; a página não é empurrada', async () => {
    configurar();
    const f = await faixa();
    document.body.appendChild(el(f));
    botaoEditar(f).click();
    await estabilizar(f);
    const campo = el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    expect(campo.classList.contains('otz-campo__controle')).toBe(true);
    expect(document.activeElement).toBe(campo);
    expect(janela(f).hasAttribute('open')).toBe(true);
    // a janela mora no <dialog>, não num bloco dentro da faixa: a altura da faixa não muda com ela
    expect(el(f).querySelector('.faixa__confirmacao')).toBeNull();
    el(f).remove();
  });

  it('Esc (o evento cancel do <dialog>) cancela sem pedir nada e limpa o motivo', async () => {
    configurar();
    const f = await faixa();
    botaoEditar(f).click();
    await estabilizar(f);
    await digitar(f, 'ajustar o modelo');
    const esc = new Event('cancel', { cancelable: true });
    janela(f).dispatchEvent(esc);
    await estabilizar(f);
    expect(esc.defaultPrevented).toBe(true);
    expect(janela(f).hasAttribute('open')).toBe(false);
    expect(el(f).querySelector('[data-motivo]')).toBeNull();
    http.expectNone('/api/equipe/acesso-atual/editar');
    botaoEditar(f).click();
    await estabilizar(f);
    expect(el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!.value).toBe('');
  });

  it('cancelar fecha o diálogo sem pedir nada; o erro do servidor aparece e o acesso de leitura segue', async () => {
    configurar();
    const f = await faixa();
    botaoEditar(f).click();
    await estabilizar(f);
    await digitar(f, 'ajustar o modelo');
    confirmar(f).click();
    http
      .expectOne('/api/equipe/acesso-atual/editar')
      .flush({ detail: 'ja_em_edicao' }, { status: 409, statusText: 'Conflict' });
    await estabilizar(f);
    expect(texto(el(f).querySelector('[data-erro]'))).toContain('ja_em_edicao');
    expect(el(f).querySelector('.faixa--editar')).toBeNull();
    el(f).querySelector<HTMLButtonElement>('[data-acao="cancelar-edicao"]')!.click();
    await estabilizar(f);
    expect(janela(f).hasAttribute('open')).toBe(false);
    http.verify();
  });

  it('"Encerrar" chama DELETE /api/equipe/acesso-atual, fecha a aba e mostra "Acesso encerrado"', async () => {
    configurar();
    const f = await faixa();
    const fechar = vi.spyOn(window, 'close').mockImplementation(() => undefined);
    el(f).querySelector<HTMLButtonElement>('[data-acao="encerrar"]')!.click();
    const pedido = http.expectOne('/api/equipe/acesso-atual');
    expect(pedido.request.method).toBe('DELETE');
    pedido.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    expect(fechar).toHaveBeenCalled();
    expect(texto(el(f))).toContain('Acesso encerrado');
    expect(TestBed.inject(AuthService).token()).toBeNull();
  });
});

describe('CAS.14 acesso expirado: "Acesso encerrado" e nenhuma chamada à API', () => {
  it('com o relógio falso, ao vencer o acesso a faixa vira "Acesso encerrado" e o painel não pede mais dados', async () => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
    vi.setSystemTime(new Date('2026-10-31T12:00:00Z'));
    configurar();
    const f = await faixa('ver', jwt(Math.floor(Date.now() / 1000) + 60));
    expect(texto(el(f))).not.toContain('Acesso encerrado');
    await vi.advanceTimersByTimeAsync(61_000);
    await estabilizar(f);
    expect(texto(el(f))).toContain('Acesso encerrado');
    const cliente = TestBed.inject(HttpClient);
    let erro: unknown = null;
    cliente.get('/api/cliente/painel').subscribe({ error: (e: unknown) => (erro = e) });
    http.expectNone('/api/cliente/painel');
    expect(erro).toMatchObject({ status: 0 });
    TestBed.inject(PainelDoClienteService).carregar(true).subscribe();
    http.expectNone('/api/cliente/painel');
    http.verify();
  });

  it('o 401 da API encerra o acesso na própria aba, sem ir ao login e sem tocar a sessão guardada pela outra aba', async () => {
    configurar();
    localStorage.setItem(CHAVE_TOKEN, 'sessao-da-equipe');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    const f = await faixa();
    TestBed.inject(HttpClient)
      .get('/api/cliente/painel')
      .subscribe({ error: () => undefined });
    http
      .expectOne('/api/cliente/painel')
      .flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    await estabilizar(f);
    expect(texto(el(f))).toContain('Acesso encerrado');
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-da-equipe');
    expect(TestBed.inject(Router).url).not.toContain('/login');
    TestBed.inject(HttpClient)
      .get('/api/cliente/painel')
      .subscribe({ error: () => undefined });
    http.expectNone('/api/cliente/painel');
  });
});
