// Spec 37, CA37.1 no editor de Serviços: o Salvar fica habilitado com campo inválido; ao clicar nada é enviado,
// o foco vai ao primeiro campo inválido e aparece o aviso de erro. API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Servico } from '../core/api';
import { Avisos } from '../shared/avisos';
import { ServicoEditorPage } from './servico-editor.page';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

function servico(extra: Partial<Servico> = {}): Servico {
  return {
    id: 1,
    nome: 'CRM',
    webhook_url: 'https://crm.exemplo.com/hook',
    headers: { Authorization: 'Bearer token-falso-1' },
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

let http: HttpTestingController;
let anexado: HTMLElement | null = null;

beforeEach(() => {
  localStorage.clear();
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  anexado?.remove();
  anexado = null;
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(s: Servico | null): Promise<ComponentFixture<ServicoEditorPage>> {
  const f = TestBed.createComponent(ServicoEditorPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  if (s) f.componentRef.setInput('id', String(s.id));
  await estabilizar(f);
  if (s) http.expectOne(`/api/servicos/${s.id}`).flush(s);
  await estabilizar(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const salvar = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('#servico-salvar')!;
const erros = () =>
  TestBed.inject(Avisos)
    .lista()
    .filter((a) => a.tipo === 'erro')
    .map((a) => a.mensagem);

async function preencher(f: ComponentFixture<ServicoEditorPage>, parte: Record<string, unknown>): Promise<void> {
  const c = f.componentInstance as Qualquer;
  c.form.patchValue(parte);
  c.form.markAsDirty();
  await estabilizar(f);
}

async function clicarSalvar(f: ComponentFixture<unknown>): Promise<void> {
  salvar(f).focus();
  salvar(f).click();
  await estabilizar(f);
}

describe('CA37.1 Serviços: Salvar habilitado, foco e aviso', () => {
  it('CA37.1 novo serviço vazio: Salvar habilitado e nada é enviado ao clicar', async () => {
    const f = await abrir(null);
    expect(salvar(f).disabled).toBe(false);
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'POST');
  });

  it('CA37.1 novo serviço vazio: o aviso cita o campo e o foco vai ao Nome', async () => {
    const f = await abrir(null);
    await clicarSalvar(f);
    expect(erros().at(-1)).toBe('Corrija o campo Nome');
    expect(document.activeElement).toBe(el(f).querySelector('#servico-nome'));
  });

  it('CA37.1 nome válido e URL sem http(s): o foco vai à URL', async () => {
    const f = await abrir(null);
    await preencher(f, { nome: 'Novo', webhook_url: 'ftp://x' });
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'POST');
    expect(el(f).querySelector('#servico-url')!.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(el(f).querySelector('#servico-url'));
    expect(erros().at(-1)).toBe('Corrija o campo Endereço que recebe');
  });

  it('CA37.1 nome só com espaços: marca aria-invalid no nome e não envia', async () => {
    const f = await abrir(null);
    await preencher(f, { nome: '    ', webhook_url: 'https://x.exemplo.com/h' });
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'POST');
    expect(el(f).querySelector('#servico-nome')!.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(el(f).querySelector('#servico-nome'));
  });

  it('CA37.1 serviço existente sem alteração: Salvar habilitado', async () => {
    const f = await abrir(servico());
    expect(salvar(f).disabled).toBe(false);
  });

  it('CA37.1 serviço existente com nome apagado: bloqueia e foca o nome', async () => {
    const f = await abrir(servico());
    await preencher(f, { nome: '' });
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'PUT');
    expect(document.activeElement).toBe(el(f).querySelector('#servico-nome'));
  });

  it('CA37.1 corrigido o campo, o mesmo botão envia e só então desabilita ("Salvando…")', async () => {
    const f = await abrir(null);
    await clicarSalvar(f);
    await preencher(f, { nome: 'Novo', webhook_url: 'https://x.exemplo.com/h' });
    await clicarSalvar(f);
    const r = http.expectOne((x) => x.method === 'POST');
    expect(salvar(f).disabled).toBe(true);
    expect(salvar(f).textContent).toContain('Salvando…');
    r.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(salvar(f).disabled).toBe(false);
  });
});
