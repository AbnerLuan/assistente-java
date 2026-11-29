// Spec 09, CA09.11: seletor Pessoal | Atendimento no cabeçalho. Ataque: só aparece com
// outro_painel === true (nem 'true', 1, ausente) e com sessão; marca o perfil atual; clicar no
// atual não pede passe; clicar no outro pede o passe com o Bearer e navega (NAVEGAR_PARA_FORA)
// para a URL recebida; URL que não é http(s) é recusada; 401/404/429/500/rede viram mensagem sem
// sair da tela (o 401 leva ao login, como qualquer 401); clique duplo pede um passe só.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Shell } from './shell';

@Component({ template: '' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const URL_PASSE = '/api/auth/passe';
const DESTINO = 'https://atendimento.exemplo.invalid/admin/entrar#passe=aaa.bbb.ccc';

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

class AguardandoFalso {
  readonly total = signal<number | null>(null);
  readonly temFila = signal(false);
  acompanhar(): void {}
}

let falso: StatusFalso;
let http: HttpTestingController;
let navegar: ReturnType<typeof vi.fn>;

function status(extra: Partial<Status> & Record<string, unknown> = {}): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    ...extra,
  } as Status;
}

function configurar(opcoes: { sessao?: boolean } = {}): void {
  localStorage.clear();
  if (opcoes.sessao !== false) {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  }
  falso = new StatusFalso();
  navegar = vi.fn();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: navegar },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(s: Status | null): Promise<ComponentFixture<Shell>> {
  falso.status.set(s);
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function seletor(f: ComponentFixture<unknown>): HTMLElement | null {
  return el(f).querySelector('[data-seletor="perfil"]');
}

function botao(f: ComponentFixture<unknown>, perfil: string): HTMLButtonElement {
  return el(f).querySelector(`[data-seletor="perfil"] [data-perfil="${perfil}"]`) as HTMLButtonElement;
}

function erro(f: ComponentFixture<unknown>): HTMLElement | null {
  return el(f).querySelector('[data-erro="passe"]');
}

async function clicar(f: ComponentFixture<unknown>, perfil: string): Promise<void> {
  botao(f, perfil).click();
  await estabilizar(f);
}

afterEach(() => {
  http?.match('/api/equipe/tema');
  // Spec H: a equipe (master) no ATENDIMENTO consulta as atualizações para o selo do menu
  http?.match('/api/equipe/atualizacoes');
  http?.verify();
  localStorage.clear();
});

describe('Spec 09: seletor de perfil (CA09.11)', () => {
  beforeEach(() => configurar());

  it('CA09.11 sem outro_painel=true o seletor não aparece', async () => {
    for (const valor of [undefined, false, 'true', 1, null, 'false', {}, []]) {
      const f = await abrir(status({ outro_painel: valor as Qualquer, perfil: 'PESSOAL' }));
      expect(seletor(f), String(valor)).toBeNull();
      f.destroy();
    }
  });

  it('CA09.11 sem status ainda (ou com erro do status) o seletor não aparece', async () => {
    const f = await abrir(null);
    expect(seletor(f)).toBeNull();
    falso.erro.set(true);
    await estabilizar(f);
    expect(seletor(f)).toBeNull();
    f.destroy();
  });

  it('CA09.11 com outro_painel=true aparece com os dois perfis e marca o PESSOAL', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    expect(seletor(f)).not.toBeNull();
    const botoes = Array.from(seletor(f)!.querySelectorAll('button'));
    expect(botoes.map((b) => b.getAttribute('data-perfil'))).toEqual(['PESSOAL', 'ATENDIMENTO']);
    expect(botoes.map((b) => b.textContent!.trim())).toEqual(['Pessoal', 'Atendimento']);
    expect(botao(f, 'PESSOAL').getAttribute('aria-pressed')).toBe('true');
    expect(botao(f, 'ATENDIMENTO').getAttribute('aria-pressed')).toBe('false');
    f.destroy();
  });

  it('usuário do painel não vê o seletor (o passe é só do administrador); o administrador vê', async () => {
    const eu = TestBed.inject(EuService);
    const base = { id: null, login: null, nome: 'x', trocar_senha: false, permissoes: {} };
    eu.eu.set({ ...base, tipo: 'usuario', id: 7, login: 'atendente' });
    const f = await abrir(status({ outro_painel: true, perfil: 'ATENDIMENTO' }));
    expect(seletor(f)).toBeNull();
    eu.eu.set({ ...base, tipo: 'master', nome: 'Administrador' });
    await estabilizar(f);
    expect(seletor(f)).not.toBeNull();
    f.destroy();
    eu.limpar();
  });

  it('CA09.11 marca o ATENDIMENTO quando o perfil é ATENDIMENTO', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'ATENDIMENTO' }));
    expect(botao(f, 'ATENDIMENTO').getAttribute('aria-pressed')).toBe('true');
    expect(botao(f, 'PESSOAL').getAttribute('aria-pressed')).toBe('false');
    f.destroy();
  });

  it('CA09.11 perfil ausente no status conta como PESSOAL', async () => {
    const f = await abrir(status({ outro_painel: true }));
    expect(botao(f, 'PESSOAL').getAttribute('aria-pressed')).toBe('true');
    f.destroy();
  });

  it('CA09.11 o seletor some quando o status passa a outro_painel=false', async () => {
    const f = await abrir(status({ outro_painel: true }));
    expect(seletor(f)).not.toBeNull();
    falso.status.set(status({ outro_painel: false }));
    await estabilizar(f);
    expect(seletor(f)).toBeNull();
    f.destroy();
  });

  it('CA09.11 clicar no perfil atual não pede passe nem navega', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    await clicar(f, 'PESSOAL');
    http.expectNone(URL_PASSE);
    expect(navegar).not.toHaveBeenCalled();
    f.destroy();
  });

  it('CA09.11 clicar no outro pede o passe com Bearer e navega para a URL recebida', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    await clicar(f, 'ATENDIMENTO');
    const req = http.expectOne(URL_PASSE);
    expect(req.request.method).toBe('POST');
    expect(req.request.headers.get('Authorization')).toBe('Bearer tok');
    req.flush({ url: DESTINO });
    await estabilizar(f);
    expect(navegar).toHaveBeenCalledTimes(1);
    expect(navegar).toHaveBeenCalledWith(DESTINO);
    expect(erro(f)).toBeNull();
    f.destroy();
  });

  it('CA09.11 do ATENDIMENTO para o PESSOAL também (http:// local)', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'ATENDIMENTO' }));
    await clicar(f, 'PESSOAL');
    http.expectOne(URL_PASSE).flush({ url: 'http://localhost:8000/admin/entrar#passe=x.y.z' });
    await estabilizar(f);
    expect(navegar).toHaveBeenCalledWith('http://localhost:8000/admin/entrar#passe=x.y.z');
    f.destroy();
  });

  it('CA09.11 clique duplo pede um passe só', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    botao(f, 'ATENDIMENTO').click();
    botao(f, 'ATENDIMENTO').click();
    await estabilizar(f);
    expect(botao(f, 'ATENDIMENTO').disabled).toBe(true);
    botao(f, 'ATENDIMENTO').click();
    const reqs = http.match(URL_PASSE);
    expect(reqs.length).toBe(1);
    reqs[0].flush({ url: DESTINO });
    await estabilizar(f);
    expect(navegar).toHaveBeenCalledTimes(1);
    f.destroy();
  });

  for (const url of [
    'javascript:alert(1)',
    'JavaScript:alert(document.cookie)',
    ' https://atendimento.exemplo.invalid/admin/entrar#passe=x',
    '//evil.exemplo.invalid/admin/entrar#passe=x',
    'data:text/html,<script>alert(1)</script>',
    'ftp://atendimento.exemplo.invalid/',
    '/admin/entrar#passe=x',
    'https:/atendimento.exemplo.invalid',
    '',
  ]) {
    it(`CA09.11 URL não http(s) é recusada: ${JSON.stringify(url)}`, async () => {
      const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
      await clicar(f, 'ATENDIMENTO');
      http.expectOne(URL_PASSE).flush({ url });
      await estabilizar(f);
      expect(navegar).not.toHaveBeenCalled();
      expect(erro(f)?.textContent).toContain('endereço inválido');
      // Continua na tela, com o seletor e a sessão
      expect(seletor(f)).not.toBeNull();
      expect(localStorage.getItem('assistente.token')).toBe('tok');
      f.destroy();
    });
  }

  for (const corpo of [{}, { url: null }, { url: 123 }, { url: ['https://x'] }, null, 'https://x']) {
    it(`CA09.11 resposta sem url string é recusada: ${JSON.stringify(corpo)}`, async () => {
      const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
      await clicar(f, 'ATENDIMENTO');
      http.expectOne(URL_PASSE).flush(corpo as Qualquer);
      await estabilizar(f);
      expect(navegar).not.toHaveBeenCalled();
      expect(erro(f)).not.toBeNull();
      f.destroy();
    });
  }

  it('CA09.11 HTTPS em maiúsculas é aceito', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    await clicar(f, 'ATENDIMENTO');
    http.expectOne(URL_PASSE).flush({ url: 'HTTPS://ATENDIMENTO.EXEMPLO.INVALID/admin/entrar#passe=x' });
    await estabilizar(f);
    expect(navegar).toHaveBeenCalledTimes(1);
    f.destroy();
  });

  for (const [codigo, trecho] of [
    [404, 'não está disponível'],
    [429, 'Muitas tentativas'],
    [500, 'Tente de novo'],
    [503, 'Tente de novo'],
  ] as const) {
    it(`CA09.11 ${codigo} no passe vira mensagem sem sair da tela`, async () => {
      const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
      const router = TestBed.inject(Router);
      await router.navigateByUrl('/conversas');
      await clicar(f, 'ATENDIMENTO');
      http
        .expectOne(URL_PASSE)
        .flush(codigo === 429 ? { detail: 'Muitas tentativas erradas: espere um minuto' } : { detail: 'x' }, {
          status: codigo,
          statusText: 'Erro',
        });
      await estabilizar(f);
      expect(navegar).not.toHaveBeenCalled();
      expect(erro(f)?.textContent).toContain('Não foi possível abrir o painel Atendimento');
      expect(erro(f)?.textContent).toContain(trecho);
      expect(router.url).toBe('/conversas');
      expect(localStorage.getItem('assistente.token')).toBe('tok');
      // E dá para tentar de novo
      expect(botao(f, 'ATENDIMENTO').disabled).toBe(false);
      await clicar(f, 'ATENDIMENTO');
      http.expectOne(URL_PASSE).flush({ url: DESTINO });
      await estabilizar(f);
      expect(navegar).toHaveBeenCalledWith(DESTINO);
      expect(erro(f)).toBeNull();
      f.destroy();
    });
  }

  it('CA09.11 erro de rede vira mensagem sem sair da tela', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    await clicar(f, 'ATENDIMENTO');
    http.expectOne(URL_PASSE).error(new ProgressEvent('error'));
    await estabilizar(f);
    expect(navegar).not.toHaveBeenCalled();
    expect(erro(f)?.textContent).toContain('sem conexão');
    expect(localStorage.getItem('assistente.token')).toBe('tok');
    f.destroy();
  });

  it('CA09.11 a mensagem de erro não mostra o detalhe cru com o passe nem HTML', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    await clicar(f, 'ATENDIMENTO');
    http
      .expectOne(URL_PASSE)
      .flush({ detail: '<img src=x onerror=alert(1)>' }, { status: 500, statusText: 'ISE' });
    await estabilizar(f);
    expect(erro(f)!.querySelector('img')).toBeNull();
    f.destroy();
  });

  it('caso de borda 9: 401 no passe (sessão vencida) limpa a sessão e leva ao login', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    await clicar(f, 'ATENDIMENTO');
    http
      .expectOne(URL_PASSE)
      .flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    await estabilizar(f);
    await new Promise((r) => setTimeout(r, 0));
    expect(navegar).not.toHaveBeenCalled();
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2F');
    f.destroy();
  });
});

describe('Spec 09: seletor sem sessão', () => {
  beforeEach(() => configurar({ sessao: false }));

  it('CA09.11 sem sessão o seletor não aparece, mesmo com outro_painel=true', async () => {
    const f = await abrir(status({ outro_painel: true, perfil: 'PESSOAL' }));
    expect(seletor(f)).toBeNull();
    f.destroy();
  });
});
