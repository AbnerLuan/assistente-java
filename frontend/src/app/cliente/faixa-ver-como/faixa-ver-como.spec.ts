// Spec Suporte, S3 (CAS.12 a CAS.14): a aba do "ver como" e a faixa fixa. API simulada (HttpTestingController); relógio falso; só dados sintéticos.
import { Component } from '@angular/core';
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
});

describe('CAS.12 a aba lê o token do fragmento e o guarda só em memória', () => {
  it('apaga o fragmento do endereço, não grava em storage e entra no painel do cliente', async () => {
    const TOKEN = jwt(Math.floor(Date.now() / 1000) + 3600);
    configurar(`#acesso=${TOKEN}`);
    const f = TestBed.createComponent(AcessoPage);
    await estabilizar(f);
    expect(window.location.hash).toBe('');
    expect(window.location.href).not.toContain(TOKEN);
    expect(window.history.state).toBeNull();
    expect(localStorage.length).toBe(0);
    // só a marca de aba de acesso (sem token) pode ficar no sessionStorage
    expect(JSON.stringify({ ...sessionStorage })).not.toContain(TOKEN);
    expect(sessionStorage.getItem('assistente.aba_de_acesso')).toBe('1');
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
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('assinatura');
  });

  it('o token do acesso nunca vai para o storage mesmo depois de trocar', async () => {
    configurar();
    await faixa();
    TestBed.inject(AuthService).trocarTokenDeAcesso(jwt(Math.floor(Date.now() / 1000) + 600, 8));
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
    expect(localStorage.length).toBe(0);
  });
});

describe('F5 na aba do "ver como"', () => {
  it('recarregada, a aba que nasceu como acesso mostra "Acesso encerrado" e não usa a sessão do membro guardada no localStorage', async () => {
    configurar();
    sessionStorage.setItem('assistente.aba_de_acesso', '1');
    localStorage.setItem(CHAVE_TOKEN, 'sessao-da-equipe');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBeNull();
    expect(auth.emModoAcesso()).toBe(true);
    expect(auth.acessoEncerrado()).toBe(true);
    const f = TestBed.createComponent(FaixaVerComo);
    await estabilizar(f);
    http.expectNone(() => true);
    expect(texto(el(f))).toContain('Acesso encerrado');
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-da-equipe');
  });

  it('sair da aba de acesso tira a marca e não apaga a sessão do membro', async () => {
    configurar();
    localStorage.setItem(CHAVE_TOKEN, 'sessao-da-equipe');
    const auth = TestBed.inject(AuthService);
    auth.entrarComAcesso(jwt(Math.floor(Date.now() / 1000) + 600));
    auth.limpar();
    expect(sessionStorage.getItem('assistente.aba_de_acesso')).toBeNull();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-da-equipe');
  });
});

describe('CAS.13 passar a editar, com motivo', () => {
  const botaoEditar = (f: ComponentFixture<unknown>) =>
    el(f).querySelector<HTMLButtonElement>('[data-acao="editar"]')!;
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
    expect(el(f).querySelector('[data-dialogo="editar"]')).not.toBeNull();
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
    expect(el(f).querySelector('[data-dialogo="editar"]')).toBeNull();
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
    expect(el(f).querySelector('[data-dialogo="editar"]')).toBeNull();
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
