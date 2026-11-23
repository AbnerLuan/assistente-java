// Spec 37, CA37.1 no editor de Agentes: o Salvar fica habilitado com campo inválido; ao clicar nada é enviado,
// o foco vai ao primeiro campo inválido e aparece o aviso de erro. API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Agente, Opcoes } from '../core/api';
import { Avisos } from '../shared/avisos';
import { AgenteEditorPage } from './agente-editor.page';

const OPCOES: Opcoes = {
  modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
  ferramentas: ['web_search', 'lembretes'],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

function agente(extra: Partial<Agente> = {}): Agente {
  return {
    id: 3,
    nome: 'Vendas',
    system_prompt: 'Você vende.',
    modelo: 'claude-sonnet-5',
    ferramentas: ['lembretes'],
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    atualizado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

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

async function abrir(a: Agente | null): Promise<ComponentFixture<AgenteEditorPage>> {
  const f = TestBed.createComponent(AgenteEditorPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  if (a) f.componentRef.setInput('id', String(a.id));
  await estabilizar(f);
  http.expectOne('/api/opcoes').flush(OPCOES);
  if (a) http.expectOne(`/api/agentes/${a.id}`).flush(a);
  await estabilizar(f);
  if (a) http.expectOne(`/api/agentes/${a.id}/conversas`).flush([]);
  await estabilizar(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const salvar = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('#agente-salvar')!;
const rotulo = (f: ComponentFixture<unknown>, id: string) =>
  (el(f).querySelector(`label[for="${id}"]`)?.textContent ?? '').replace(/\s+/g, ' ').trim();
const erros = () =>
  TestBed.inject(Avisos)
    .lista()
    .filter((a) => a.tipo === 'erro')
    .map((a) => a.mensagem);

async function preencher(f: ComponentFixture<AgenteEditorPage>, parte: Partial<Record<string, unknown>>): Promise<void> {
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

describe('CA37.1 Agentes: Salvar habilitado, foco e aviso', () => {
  it('CA37.1 novo agente vazio: Salvar habilitado; clicar não envia e foca o Nome', async () => {
    const f = await abrir(null);
    expect(salvar(f).disabled).toBe(false);
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'POST');
    expect(erros().at(-1)).toBe(`Corrija o campo ${rotulo(f, 'agente-nome')}`);
    expect(document.activeElement).toBe(el(f).querySelector('#agente-nome'));
  });

  it('CA37.1 nome só com espaços: bloqueia, foca o nome e marca aria-invalid', async () => {
    const f = await abrir(null);
    await preencher(f, { nome: '     ', system_prompt: 'p' });
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'POST');
    expect(el(f).querySelector('#agente-nome')!.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(el(f).querySelector('#agente-nome'));
  });

  it('CA37.1 nome válido e prompt só de espaços: o foco vai ao prompt', async () => {
    const f = await abrir(null);
    await preencher(f, { nome: 'Novo', system_prompt: '   \n ' });
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'POST');
    expect(document.activeElement).toBe(el(f).querySelector('#agente-prompt'));
    expect(erros().at(-1)).toBe(`Corrija o campo ${rotulo(f, 'agente-prompt')}`);
  });

  it('CA37.1 nome com 101 caracteres: bloqueia; com 100 envia', async () => {
    const f = await abrir(null);
    await preencher(f, { nome: 'n'.repeat(101), system_prompt: 'p' });
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'POST');
    await preencher(f, { nome: 'n'.repeat(100) });
    await clicarSalvar(f);
    expect(http.expectOne((r) => r.method === 'POST').request.body.nome).toBe('n'.repeat(100));
  });

  it('CA37.1 agente existente sem alteração: Salvar habilitado (só o envio desabilita)', async () => {
    const f = await abrir(agente());
    expect(salvar(f).disabled).toBe(false);
  });

  it('CA37.1 agente existente com nome apagado: bloqueia e foca o nome', async () => {
    const f = await abrir(agente());
    await preencher(f, { nome: '' });
    await clicarSalvar(f);
    http.expectNone((r) => r.method === 'PUT');
    expect(document.activeElement).toBe(el(f).querySelector('#agente-nome'));
  });

  it('CA37.1 durante o envio o Salvar desabilita e mostra "Salvando…"', async () => {
    const f = await abrir(null);
    await preencher(f, { nome: 'Novo', system_prompt: 'p' });
    await clicarSalvar(f);
    const r = http.expectOne((x) => x.method === 'POST');
    expect(salvar(f).disabled).toBe(true);
    expect(salvar(f).textContent).toContain('Salvando…');
    r.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(salvar(f).disabled).toBe(false);
  });
});
