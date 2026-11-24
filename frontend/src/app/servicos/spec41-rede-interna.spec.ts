// Spec 41, CA41.8 (campo do painel): "Permitir endereço da rede interna" fica desabilitado para o usuário do painel
// e habilitado para o dono; só o dono manda o valor, no criar e no testar sem id. API simulada; dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Eu } from '../core/api';
import { EuService } from '../core/eu.service';
import { ServicoEditorPage } from './servico-editor.page';
import { estabilizar, master, usuario } from '../test/spec40';

@Component({ template: '' })
class Fora {}

let http: HttpTestingController;
let anexado: HTMLElement | null = null;

function preparar(eu: Eu): void {
  localStorage.clear();
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Fora }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(eu);
}

afterEach(() => {
  anexado?.remove();
  anexado = null;
});

async function abrirNovo(): Promise<ComponentFixture<ServicoEditorPage>> {
  const f = TestBed.createComponent(ServicoEditorPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  await estabilizar(f);
  return f;
}

async function preencher(f: ComponentFixture<ServicoEditorPage>, parte: Record<string, unknown>): Promise<void> {
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  (f.componentInstance as any).form.patchValue(parte);
  await estabilizar(f);
}

const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const caixa = (f: ComponentFixture<unknown>) => raiz(f).querySelector<HTMLInputElement>('#servico-rede-interna')!;
const marcar = async (f: ComponentFixture<ServicoEditorPage>, valor: boolean) => {
  const c = caixa(f);
  c.checked = valor;
  c.dispatchEvent(new Event('change'));
  await estabilizar(f);
};

describe('CA41.8 editor de Serviço: permite_rede_interna só o dono muda', () => {
  it('CA41.8 usuário do painel com editar Serviços: o campo existe e está desabilitado', async () => {
    preparar(usuario({ servicos: 'editar' }));
    const f = await abrirNovo();
    expect(caixa(f)).not.toBeNull();
    expect(caixa(f).disabled).toBe(true);
    expect(raiz(f).textContent).toContain('Permitir endereço da rede interna (só o administrador)');
  });

  it('CA41.8 usuário que só vê Serviços: o campo também fica desabilitado', async () => {
    preparar(usuario({ servicos: 'ver' }));
    const f = await abrirNovo();
    expect(caixa(f).disabled).toBe(true);
  });

  it('CA41.8 dono: o campo está habilitado, desmarcado por padrão', async () => {
    preparar(master());
    const f = await abrirNovo();
    expect(caixa(f).disabled).toBe(false);
    expect(caixa(f).checked).toBe(false);
  });

  it('CA41.8 usuário do painel não consegue marcar nem por evento: o salvar não leva o campo', async () => {
    preparar(usuario({ servicos: 'editar' }));
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    await marcar(f, true); // força o evento mesmo com o controle desabilitado
    raiz(f).querySelector<HTMLButtonElement>('#servico-salvar')!.click();
    await estabilizar(f);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos');
    expect(req.request.body).not.toHaveProperty('permite_rede_interna');
    req.flush({ id: 9, nome: 'Novo', webhook_url: 'https://exemplo.example.com/h', headers: {}, ativo: true, criado_em: 'x' });
  });

  it('CA41.8 usuário do painel: Testar sem id não leva o campo', async () => {
    preparar(usuario({ servicos: 'editar' }));
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    raiz(f).querySelector<HTMLButtonElement>('#servico-testar')!.click();
    await estabilizar(f);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos/testar');
    expect(req.request.body).not.toHaveProperty('permite_rede_interna');
    req.flush({ ok: true, status: 200, tempo_ms: 5, corpo: '', erro: null });
  });

  it('CA41.8 dono marca: o salvar e o testar sem id levam permite_rede_interna true', async () => {
    preparar(master());
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'http://servico-interno:8000/h' });
    await marcar(f, true);
    expect(caixa(f).checked).toBe(true);
    raiz(f).querySelector<HTMLButtonElement>('#servico-testar')!.click();
    await estabilizar(f);
    const teste = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos/testar');
    expect(teste.request.body.permite_rede_interna).toBe(true);
    teste.flush({ ok: true, status: 200, tempo_ms: 5, corpo: '', erro: null });
    await estabilizar(f);
    raiz(f).querySelector<HTMLButtonElement>('#servico-salvar')!.click();
    await estabilizar(f);
    const salvar = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos');
    expect(salvar.request.body.permite_rede_interna).toBe(true);
    salvar.flush({ id: 9, nome: 'Novo', webhook_url: 'http://servico-interno:8000/h', headers: {}, ativo: true, criado_em: 'x' });
  });

  it('CA41.8 dono sem marcar: manda false explícito (não omite), para poder desligar depois', async () => {
    preparar(master());
    const f = await abrirNovo();
    await preencher(f, { nome: 'Novo', webhook_url: 'https://exemplo.example.com/h' });
    raiz(f).querySelector<HTMLButtonElement>('#servico-salvar')!.click();
    await estabilizar(f);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos');
    expect(req.request.body.permite_rede_interna).toBe(false);
    req.flush({ id: 9, nome: 'Novo', webhook_url: 'https://exemplo.example.com/h', headers: {}, ativo: true, criado_em: 'x' });
  });

  it('CA41.8 o texto do risco aparece e não cita segredo nem variável de ambiente', async () => {
    preparar(master());
    const f = await abrirNovo();
    const t = raiz(f).textContent ?? '';
    expect(t).toContain('endereços internos');
    expect(t).not.toMatch(/\.env|PAINEL_MASTER_SECRET/);
  });
});
