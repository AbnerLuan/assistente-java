// Spec Suporte, S3 (D8): o botão "Ver como" da lista e da ficha. API simulada (HttpTestingController); a aba nova é simulada (window.open); só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ClienteDoSuporte } from '../core/api';
import { ClientesPage } from './clientes.page';
import { FichaClientePage } from './ficha-cliente.page';
import { VerComoService } from './ver-como.service';

const TOKEN_DO_ACESSO = 'TOKEN.DO.ACESSO-sintetico';

function cliente(id: number, nome: string): ClienteDoSuporte {
  return {
    id,
    nome,
    situacao: 'ativo',
    assinatura: 'teste',
    numeros_total: 1,
    numeros_conectados: 1,
    numero_pior_status: null,
    numero_pior_status_em: null,
    ultima_recebida_em: null,
    falhas_24h: 0,
    esperando_agora: 0,
    custo_ia_mes_usd: 0,
    limite_custo_ia_usd: 20,
    custo_ia_percentual: 0,
    inicio_do_teste: null,
    dia_do_teste: null,
    minutos_de_suporte_mes: 0,
    calculado_em: '2026-10-15T14:29:00',
    atualizado_ha_s: 30,
    erro_em: null,
    atencao: [],
  };
}

interface AbaFalsa {
  location: { href: string };
  opener: unknown;
  close: ReturnType<typeof vi.fn>;
}

let http: HttpTestingController;
let aba: AbaFalsa;
let abrir: ReturnType<typeof vi.spyOn>;

const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function configurar(extra: object[] = []): void {
  localStorage.clear();
  sessionStorage.clear();
  localStorage.setItem('assistente.token', 'tok-da-equipe');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  aba = { location: { href: '' }, opener: 'origem', close: vi.fn() };
  abrir = vi.spyOn(window, 'open').mockImplementation(() => aba as unknown as Window);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      ...extra,
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
  sessionStorage.clear();
});

describe('"Ver como" na lista de clientes', () => {
  let f: ComponentFixture<ClientesPage>;

  beforeEach(() => {
    configurar();
    f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http
      .expectOne('/api/equipe/suporte/clientes')
      .flush([cliente(11, 'Clínica Sintética A'), cliente(2, 'Clínica Sintética B')]);
    f.detectChanges();
  });

  it('abre o acesso em modo ver pela rota da F4 e leva o token à aba nova, no fragmento, sem guardá-lo', () => {
    const botoes = (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
      '[data-tabela] [data-ver-como]',
    );
    expect(botoes.length).toBe(2);
    botoes[1].click();
    // a aba abre já, no clique, e perde o vínculo com esta
    expect(abrir).toHaveBeenCalledWith('about:blank', '_blank');
    expect(aba.opener).toBeNull();
    const pedido = http.expectOne('/api/equipe/clientes/2/acesso');
    expect(pedido.request.method).toBe('POST');
    expect(pedido.request.body).toEqual({ modo: 'ver' });
    pedido.flush({
      token: TOKEN_DO_ACESSO,
      expira_em: '2026-10-31T13:00:00Z',
      cliente_id: 2,
      modo: 'ver',
    });
    expect(aba.location.href).toContain('/acesso#acesso=');
    expect(aba.location.href).toContain(encodeURIComponent(TOKEN_DO_ACESSO));
    // U6: o cliente do acesso vai junto no fragmento (a tela de encerrado volta à ficha dele)
    expect(aba.location.href).toContain('&cliente=2');
    // o token não fica neste painel
    expect(localStorage.getItem('assistente.token')).toBe('tok-da-equipe');
    expect(localStorage.length).toBe(2);
    expect(sessionStorage.length).toBe(0);
    expect(JSON.stringify(TestBed.inject(VerComoService).erro())).not.toContain(TOKEN_DO_ACESSO);
    expect(window.location.href).not.toContain(TOKEN_DO_ACESSO);
    // Spec U14: a lista pede também a contagem de bases em bloco único; estas specs não a exercitam
    http.match((r) => r.url.endsWith('/bases-em-bloco-unico'));
    http.verify();
  });

  it('o cartão do celular tem o mesmo botão', () => {
    const botoes = (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
      '[data-cartoes] [data-ver-como]',
    );
    expect(botoes.length).toBe(2);
    botoes[0].click();
    http
      .expectOne('/api/equipe/clientes/11/acesso')
      .flush({ token: TOKEN_DO_ACESSO, expira_em: 'x', cliente_id: 11, modo: 'ver' });
    expect(aba.location.href).toContain('#acesso=');
  });

  it('se a abertura falha, fecha a aba em branco e mostra o erro da API', () => {
    (f.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('[data-tabela] [data-ver-como]')!
      .click();
    http
      .expectOne('/api/equipe/clientes/11/acesso')
      .flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(aba.close).toHaveBeenCalled();
    expect(aba.location.href).toBe('');
    expect(texto((f.nativeElement as HTMLElement).querySelector('[data-erro-ver-como]'))).toContain(
      'Cliente não encontrado',
    );
  });

  it('pop-up bloqueado: avisa e não pede o acesso ao servidor', () => {
    abrir.mockImplementation(() => null);
    (f.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('[data-tabela] [data-ver-como]')!
      .click();
    f.detectChanges();
    http.expectNone('/api/equipe/clientes/11/acesso');
    expect(texto((f.nativeElement as HTMLElement).querySelector('[data-erro-ver-como]'))).toContain(
      'bloqueou a aba nova',
    );
    expect(
      (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('[data-ver-como]')!
        .disabled,
    ).toBe(false);
  });
});

describe('"Ver como" na ficha do cliente', () => {
  it('o botão do cabeçalho abre o acesso do cliente da ficha', () => {
    configurar([
      {
        provide: ActivatedRoute,
        useValue: { snapshot: { paramMap: convertToParamMap({ id: '5' }) } },
      },
    ]);
    const f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
    http
      .expectOne('/api/equipe/suporte/clientes/5')
      .flush({}, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    const botao = (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '[data-ver-como]',
    )!;
    expect(texto(botao)).toBe('Ver como');
    botao.click();
    http
      .expectOne('/api/equipe/clientes/5/acesso')
      .flush({ token: TOKEN_DO_ACESSO, expira_em: 'x', cliente_id: 5, modo: 'ver' });
    expect(aba.location.href).toContain('#acesso=');
  });
});
