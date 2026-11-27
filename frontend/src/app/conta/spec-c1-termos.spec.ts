// Spec C, C1, item 7 e D8: a tela "Termos" do cliente (documentos vigentes, o que já foi aceito, aceitar).
// API simulada; só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AceiteDoCliente, TermoVigente } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { TermosPage } from './termos.page';

const TERMOS: TermoVigente[] = [
  { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '1', sha256: 'a'.repeat(64), exige_novo_aceite: false },
  { documento: 'termo-de-risco-da-conexao', titulo: 'Termo de risco da conexão', versao: '2', sha256: 'b'.repeat(64), exige_novo_aceite: true },
];
const ACEITOS: AceiteDoCliente[] = [
  { documento: 'termos-de-uso', versao: '1', aceito_em: '2026-11-25T14:02:00Z', origem: 'manual' },
  { documento: 'termo-de-risco-da-conexao', versao: '1', aceito_em: '2026-11-25T14:02:00Z', origem: 'manual' },
];

let http: HttpTestingController;
let f: ComponentFixture<TermosPage>;

const el = () => f.nativeElement as HTMLElement;
const q = <T extends Element>(s: string) => el().querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const linha = (doc: string) => q(`[data-documento="${doc}"]`);

function abrir(aceites: AceiteDoCliente[] = ACEITOS): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  f = TestBed.createComponent(TermosPage);
  f.detectChanges();
  http.expectOne('/api/conta/termos').flush(TERMOS);
  http.expectOne('/api/conta/aceites').flush(aceites);
  f.detectChanges();
}

afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Termos (C1)', () => {
  it('marca como aceito só o documento cuja versão vigente foi aceita', () => {
    abrir();
    expect(linha('termos-de-uso')!.querySelector('[data-aceito]')).not.toBeNull();
    // aceitou a versão 1 do termo de risco, mas a vigente é a 2
    expect(linha('termo-de-risco-da-conexao')!.querySelector('[data-pendente]')).not.toBeNull();
    expect(q('[data-aceitar]')).not.toBeNull();
  });

  it('lê o texto da versão vigente sob demanda e fecha', () => {
    abrir();
    linha('termo-de-risco-da-conexao')!.querySelector<HTMLButtonElement>('[data-ler]')!.click();
    f.detectChanges();
    http.expectOne('/api/conta/termos/termo-de-risco-da-conexao/2').flush('# Termo\n\nTexto de exemplo.');
    f.detectChanges();
    expect(q('[data-texto]')!.textContent).toContain('Texto de exemplo.');
    linha('termo-de-risco-da-conexao')!.querySelector<HTMLButtonElement>('[data-ler]')!.click();
    f.detectChanges();
    expect(q('[data-texto]')).toBeNull();
  });

  it('aceita só os pendentes, recarrega e mostra tudo em dia', () => {
    abrir();
    q<HTMLButtonElement>('[data-aceitar]')!.click();
    const r = http.expectOne('/api/conta/aceites' );
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ documentos: [{ documento: 'termo-de-risco-da-conexao', versao: '2' }] });
    r.flush({ ok: true }, { status: 201, statusText: 'Created' });
    http.expectOne('/api/conta/termos').flush(TERMOS);
    http.expectOne((x) => x.method === 'GET' && x.url === '/api/conta/aceites').flush([
      ...ACEITOS,
      { documento: 'termo-de-risco-da-conexao', versao: '2', aceito_em: '2026-11-26T10:00:00Z', origem: 'painel' },
    ]);
    f.detectChanges();
    expect(q('[data-aceitar]')).toBeNull();
    expect(q('[data-em-dia]')).not.toBeNull();
  });

  it('usuário que não é o responsável recebe 403 e vê a explicação', () => {
    abrir();
    q<HTMLButtonElement>('[data-aceitar]')!.click();
    http.expectOne('/api/conta/aceites').flush({ detail: 'responsavel' }, { status: 403, statusText: 'Forbidden' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toContain('Só o responsável');
    expect(q('[data-aceitar]')).not.toBeNull();
  });

  it('falha ao carregar mostra o erro e "Tentar de novo"', () => {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(TermosPage);
    f.detectChanges();
    http.expectOne('/api/conta/termos').flush({ detail: 'Falha' }, { status: 500, statusText: 'Server Error' });
    f.detectChanges();
    expect(q('[data-erro-carga]')).not.toBeNull();
    q<HTMLButtonElement>('[data-erro-carga] button')!.click();
    http.expectOne('/api/conta/termos').flush(TERMOS);
    // a chamada de aceites da carga que falhou foi cancelada pelo forkJoin e segue na lista do dublê
    http.match('/api/conta/aceites').find((r) => !r.cancelled)!.flush([]);
    f.detectChanges();
    expect(q('[data-erro-carga]')).toBeNull();
    expect(el().querySelectorAll('[data-termo]').length).toBe(2);
  });
});
