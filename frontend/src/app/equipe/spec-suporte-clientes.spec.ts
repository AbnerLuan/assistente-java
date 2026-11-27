// Spec Suporte, S1: a lista de clientes da equipe. API simulada (HttpTestingController); só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ClienteDoSuporte } from '../core/api';
import { ClientesPage } from './clientes.page';

function cliente(extra: Partial<ClienteDoSuporte>): ClienteDoSuporte {
  return {
    id: 1,
    nome: 'Clínica Sintética A',
    situacao: 'ativo',
    assinatura: 'teste',
    numeros_total: 2,
    numeros_conectados: 1,
    numero_pior_status: 'desconectado',
    numero_pior_status_em: '2026-10-15T13:50:00',
    ultima_recebida_em: '2026-10-15T13:00:00',
    falhas_24h: 1,
    esperando_agora: 0,
    custo_ia_mes_usd: 17,
    limite_custo_ia_usd: 20,
    custo_ia_percentual: 85,
    inicio_do_teste: '2026-10-12',
    dia_do_teste: 3,
    minutos_de_suporte_mes: 20,
    calculado_em: '2026-10-15T14:29:00',
    atualizado_ha_s: 190,
    erro_em: null,
    atencao: ['numero_desconectado', 'falhas', 'custo_80'],
    ...extra,
  };
}

const A = cliente({});
const B = cliente({
  id: 2,
  nome: 'Clínica Sintética B',
  assinatura: 'sem_assinatura',
  numeros_total: 0,
  numeros_conectados: 0,
  numero_pior_status: null,
  numero_pior_status_em: null,
  ultima_recebida_em: null,
  falhas_24h: 0,
  custo_ia_mes_usd: 0,
  custo_ia_percentual: 0,
  dia_do_teste: null,
  minutos_de_suporte_mes: 0,
  atualizado_ha_s: 30,
  atencao: [],
});

let http: HttpTestingController;
let f: ComponentFixture<ClientesPage>;

const el = () => f.nativeElement as HTMLElement;
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  f = TestBed.createComponent(ClientesPage);
  f.detectChanges();
});

afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Lista de clientes da equipe (S1)', () => {
  it('pede a lista ao servidor e mostra, na ordem dele, a tabela e os cartões com os sinais de cada cliente', () => {
    const r = http.expectOne('/api/equipe/suporte/clientes');
    expect(r.request.method).toBe('GET');
    expect(texto(el().querySelector('[data-carregando]'))).toContain('Carregando');
    r.flush([A, B]);
    f.detectChanges();

    const linhas = el().querySelectorAll('[data-tabela] [data-cliente]');
    expect(linhas.length).toBe(2);
    expect(texto(linhas[0])).toContain('Clínica Sintética A');
    expect(texto(linhas[0])).toContain('Em teste');
    expect(texto(linhas[0])).toContain('1 de 2 conectados (desconectado)');
    expect(texto(linhas[0])).toContain('15/10 13:00');
    expect(texto(linhas[0])).toContain('US$ 17,00 (85%)');
    expect(texto(linhas[0])).toContain('Número desconectado');
    expect(texto(linhas[0])).toContain('Custo de IA a 80%');
    expect(texto(linhas[1])).toContain('Sem assinatura');
    expect(texto(linhas[1])).toContain('Nenhum');
    expect(linhas[1].querySelectorAll('[data-selo]').length).toBe(0);
    expect(el().querySelectorAll('[data-cartoes] [data-cartao]').length).toBe(2);
    expect(texto(el().querySelector('[data-atualizado]'))).toBe('Atualizado há 3 min.');
  });

  it('cada cliente tem o botão da ficha apontando para o id dele', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([A, B]);
    f.detectChanges();
    const fichas = Array.from(el().querySelectorAll<HTMLAnchorElement>('[data-tabela] [data-ficha]'));
    expect(fichas.map((a) => a.getAttribute('href'))).toEqual(['/equipe/clientes/1', '/equipe/clientes/2']);
  });

  it('o filtro de situação refaz o pedido com o parâmetro', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([A, B]);
    f.detectChanges();
    const s = el().querySelector<HTMLSelectElement>('#clientes-situacao')!;
    s.value = 'suspenso';
    s.dispatchEvent(new Event('change'));
    const r = http.expectOne('/api/equipe/suporte/clientes?situacao=suspenso');
    r.flush([]);
    f.detectChanges();
    expect(texto(el().querySelector('[data-vazio]'))).toContain('Nenhum cliente');
  });

  it('antes da primeira fotografia os campos aparecem como traço, sem "atualizado há"', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([
      cliente({
        numeros_total: null,
        numeros_conectados: null,
        assinatura: null,
        ultima_recebida_em: null,
        falhas_24h: null,
        custo_ia_mes_usd: null,
        custo_ia_percentual: null,
        dia_do_teste: null,
        minutos_de_suporte_mes: null,
        calculado_em: null,
        atualizado_ha_s: null,
        atencao: [],
      }),
    ]);
    f.detectChanges();
    expect(el().querySelector('[data-atualizado]')).toBeNull();
    expect(texto(el().querySelector('[data-cliente]'))).toContain('—');
  });

  it('com o suporte desligado (404) mostra o aviso e não a lista', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(texto(el().querySelector('[data-erro]'))).toContain('não está ligado');
    expect(el().querySelector('[data-cliente]')).toBeNull();
  });

  it('nenhum dado de contato nem conteúdo de conversa é pedido ou mostrado: só os campos do contrato', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([A]);
    f.detectChanges();
    expect(el().textContent).not.toMatch(/whatsapp\.net|jid|telefone/i);
  });

  it('a primeira fotografia que falhou mostra "sem fotografia ainda" e nenhum "atualizado há"', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([
      cliente({ numeros_total: null, numeros_conectados: null, calculado_em: null, atualizado_ha_s: null, erro_em: '2026-10-15T14:30:00', atencao: ['fotografia_falhou'] }),
    ]);
    f.detectChanges();
    expect(texto(el().querySelector('[data-cliente]'))).toContain('Sem fotografia ainda');
    expect(texto(el().querySelector('[data-cliente]'))).toContain('Dados desatualizados');
    expect(el().querySelector('[data-atualizado]')).toBeNull();
  });

  it('"Ver como" abre o acesso só de leitura da F4 e leva o token à aba nova no fragmento', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([A, B]);
    f.detectChanges();
    const abrir = vi.spyOn(window, 'open').mockReturnValue(null);
    el().querySelectorAll<HTMLButtonElement>('[data-tabela] [data-ver-como]')[1].click();
    const r = http.expectOne('/api/equipe/clientes/2/acesso');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ modo: 'ver' });
    r.flush({ token: 'tok.de/acesso', expira_em: '2026-10-15T15:30:00', cliente_id: 2, modo: 'ver' }, { status: 201, statusText: 'Created' });
    expect(abrir).toHaveBeenCalledWith('/#acesso=tok.de%2Facesso', '_blank', 'noopener');
    expect(JSON.stringify({ ...localStorage })).not.toContain('tok.de/acesso');
    abrir.mockRestore();
  });

  it('"Ver como" que o servidor recusa mostra o erro e não abre aba', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([A]);
    f.detectChanges();
    const abrir = vi.spyOn(window, 'open').mockReturnValue(null);
    el().querySelector<HTMLButtonElement>('[data-tabela] [data-ver-como]')!.click();
    http.expectOne('/api/equipe/clientes/1/acesso').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    f.detectChanges();
    expect(texto(el().querySelector('[data-erro-acesso]'))).toContain('master');
    expect(abrir).not.toHaveBeenCalled();
    abrir.mockRestore();
  });
});
