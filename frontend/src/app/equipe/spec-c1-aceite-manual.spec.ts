// Spec C, C1, item 7 e D8: o registro de aceite manual pela equipe. API simulada; só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { ClienteDoSuporte, TermoVigente } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { AceiteManualPage } from './aceite-manual.page';

const TERMOS: TermoVigente[] = [
  { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '1', sha256: 'a'.repeat(64), exige_novo_aceite: false },
  { documento: 'termo-de-risco-da-conexao', titulo: 'Termo de risco da conexão', versao: '2', sha256: 'b'.repeat(64), exige_novo_aceite: true },
];

const CLIENTES = [
  { id: 7, nome: 'Studio Aurora', situacao: 'ativo' },
  { id: 9, nome: 'Clínica Brisa', situacao: 'ativo' },
] as ClienteDoSuporte[];

let http: HttpTestingController;
let f: ComponentFixture<AceiteManualPage>;

const el = () => f.nativeElement as HTMLElement;
const q = <T extends Element>(s: string) => el().querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function digitar(id: string, valor: string): void {
  const i = q<HTMLInputElement>('#' + id)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

function escolher(valor: string): void {
  const s = q<HTMLSelectElement>('#aceite-documento')!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
  f.detectChanges();
}

function criar(cliente?: string): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      {
        provide: ActivatedRoute,
        useValue: { snapshot: { queryParamMap: convertToParamMap(cliente ? { cliente } : {}) } },
      },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  f = TestBed.createComponent(AceiteManualPage);
  f.detectChanges();
  http.expectOne('/api/equipe/suporte/clientes').flush(CLIENTES);
  http.expectOne('/api/conta/termos').flush(TERMOS);
  f.detectChanges();
}

afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Registrar aceite manual (C1)', () => {
  it('lista os documentos vigentes e traz o cliente do link', () => {
    criar('7');
    expect(q<HTMLSelectElement>('#aceite-cliente')!.value).toBe('7');
    const opcoes = Array.from(el().querySelectorAll('#aceite-documento option')).map((o) => texto(o));
    expect(opcoes).toEqual(['Escolha o documento', 'Termos de uso (versão 1)', 'Termo de risco da conexão (versão 2)']);
  });

  it('sem cliente, documento ou evidência não chama a API', () => {
    criar();
    q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    http.expectNone((r) => r.url.includes('/api/equipe/clientes'));
    expect(texto(q('[data-erro]'))).toContain('Corrija os campos marcados');
    expect(el().querySelectorAll('.otz-campo--invalido').length).toBe(3);
  });

  it('registra com a versão vigente do documento escolhido e confirma', () => {
    criar('7');
    escolher('termo-de-risco-da-conexao');
    digitar('aceite-evidencia', 'WhatsApp da Ju, 25/11 14:02');
    q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/equipe/clientes/7/aceites');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({
      documento: 'termo-de-risco-da-conexao',
      versao: '2',
      evidencia: 'WhatsApp da Ju, 25/11 14:02',
    });
    r.flush({ ok: true }, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(texto(q('[data-feito]'))).toContain('Termo de risco da conexão');
    expect(TestBed.inject(Avisos).lista().some((a) => a.tipo === 'sucesso')).toBe(true);
    expect(q<HTMLInputElement>('#aceite-evidencia')!.value).toBe('');
  });

  it('404 (cliente que sumiu depois de listado) mostra o erro do servidor', () => {
    criar('9');
    escolher('termos-de-uso');
    digitar('aceite-evidencia', 'WhatsApp');
    q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/equipe/clientes/9/aceites').flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toBe('Cliente não encontrado');
    expect(q('[data-feito]')).toBeNull();
  });
});
