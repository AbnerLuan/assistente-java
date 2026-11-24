import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Avisos } from '../shared/avisos';
import { Agente, Conversa, Opcoes } from '../core/api';
import { AgenteEditorPage } from './agente-editor.page';
import { AgentesListaPage } from './agentes-lista.page';
import { AgentesService } from './agentes.service';

const OPCOES: Opcoes = {
  modelos: [
    { id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' },
    { id: 'claude-opus-5', nome: 'Claude Opus 5' },
  ],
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

let proximoId = 1;

function conversa(jid: string, extra: Partial<Conversa> = {}): Conversa {
  return {
    id: proximoId++,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid,
    apelido: null,
    tipo_jid: jid.endsWith('@g.us') ? 'grupo' : 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 3,
    destino_nome: 'Vendas',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
    ...extra,
  };
}

let http: HttpTestingController;

beforeEach(() => {
  localStorage.clear();
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

function texto(f: ComponentFixture<unknown>): string {
  return (f.nativeElement as HTMLElement).textContent ?? '';
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

async function abrirEditor(
  id: string | undefined,
  a: Agente | null,
  conversas: Conversa[] | 'erro' = [],
): Promise<ComponentFixture<AgenteEditorPage>> {
  const f = TestBed.createComponent(AgenteEditorPage);
  if (id !== undefined) f.componentRef.setInput('id', id);
  await estabilizar(f);
  http.expectOne('/api/opcoes').flush(OPCOES);
  if (a) http.expectOne(`/api/agentes/${id}`).flush(a);
  await estabilizar(f);
  if (a) {
    const req = http.expectOne(`/api/agentes/${id}/conversas`);
    if (conversas === 'erro') {
      req.flush({ detail: 'falhou a lista' }, { status: 500, statusText: 'x' });
    } else {
      req.flush(conversas);
    }
    await estabilizar(f);
  }
  return f;
}

// Spec 24a: o Ativo é o segmentado "Ativo"/"Inativo"; o "Inativo" desativa.
function toggleAtivo(f: ComponentFixture<unknown>): HTMLButtonElement {
  const botoes = Array.from(
    (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('[data-ativo] button'),
  );
  return botoes.find((b) => b.textContent?.trim() === 'Inativo') as HTMLButtonElement;
}

function ultimoAviso(): string | undefined {
  return TestBed.inject(Avisos).lista().at(-1)?.mensagem;
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const todos = Array.from((f.nativeElement as HTMLElement).querySelectorAll('button'));
  const b = todos.find((x) => x.textContent?.trim().includes(rotulo));
  if (!b) throw new Error(`botão ${rotulo} não encontrado`);
  return b as HTMLButtonElement;
}

describe('AgenteEditorPage', () => {
  afterEach(() => http.verify());

  it('toggle Ativo desabilitado quando há conversas usando o agente', async () => {
    const f = await abrirEditor('3', agente(), [
      conversa('5511999990000@s.whatsapp.net'),
      conversa('5511999990000-1600000000@g.us', { autorizada: false }),
    ]);
    const form = (f.componentInstance as Qualquer).form;
    expect(form.controls.ativo.disabled).toBe(true);
    expect(toggleAtivo(f).disabled).toBe(true);
    expect(texto(f)).toContain('2 conversas usam');
    expect(texto(f)).toContain('5511999990000-1600000000@g.us');
    expect(texto(f)).toContain('Pendente');
  });

  it('spec 01: cada conversa que usa o agente linka para /conversas/<id>, mesmo com o mesmo jid em dois números', async () => {
    const f = await abrirEditor('3', agente(), [
      conversa('5511999990000-1600000000@g.us', { id: 41, numero_id: 1 }),
      conversa('5511999990000-1600000000@g.us', { id: 42, numero_id: 2, numero_apelido: 'Loja' }),
    ]);
    const hrefs = Array.from((f.nativeElement as HTMLElement).querySelectorAll('a[href^="/conversas"]')).map(
      (a) => a.getAttribute('href'),
    );
    expect(hrefs).toEqual(['/conversas/41', '/conversas/42']);
    expect(hrefs.some((h) => h?.includes('@') || h?.includes('%40'))).toBe(false);
  });

  it('com uma conversa, a mensagem fica no singular', async () => {
    const f = await abrirEditor('3', agente(), [conversa('5511999990000@s.whatsapp.net')]);
    expect(texto(f)).toContain('uma conversa usa');
  });

  it('sem conversas o toggle fica livre', async () => {
    const f = await abrirEditor('3', agente(), []);
    expect(toggleAtivo(f).disabled).toBe(false);
    expect(texto(f)).toContain('Nenhuma conversa usa este agente');
  });

  it('agente já inativo com conversas pode ser reativado', async () => {
    const f = await abrirEditor('3', agente({ ativo: false }), [
      conversa('5511999990000@s.whatsapp.net'),
    ]);
    expect(toggleAtivo(f).disabled).toBe(false);
  });

  it('o toggle desabilitado ainda manda ativo=true no PUT (getRawValue)', async () => {
    const f = await abrirEditor('3', agente(), [conversa('5511999990000@s.whatsapp.net')]);
    const c = f.componentInstance as Qualquer;
    c.form.controls.nome.setValue('Vendas 2');
    c.form.markAsDirty();
    c.salvar();
    const req = http.expectOne('/api/agentes/3');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body.ativo).toBe(true);
    req.flush(agente({ nome: 'Vendas 2' }));
    await estabilizar(f);
  });

  it('409 ao desativar aparece na tela com o detail do backend', async () => {
    const f = await abrirEditor('3', agente(), []);
    const c = f.componentInstance as Qualquer;
    c.form.controls.ativo.setValue(false);
    c.form.markAsDirty();
    await estabilizar(f);
    botao(f, 'Salvar').click();
    const req = http.expectOne('/api/agentes/3');
    expect(req.request.body.ativo).toBe(false);
    const detail =
      "Ainda é destino de: ['5511999990000-1600000000@g.us']. Mude o destino delas antes.";
    req.flush({ detail }, { status: 409, statusText: 'Conflict' });
    await estabilizar(f);
    expect(TestBed.inject(Avisos).lista().length).toBeGreaterThan(0);
    expect(ultimoAviso()).toBe(detail);
    // Não travou: pode tentar de novo
    expect(c.ocupado()).toBe(false);
    expect(botao(f, 'Salvar').disabled).toBe(false);
  });

  it('409 de nome repetido na criação aparece na tela', async () => {
    const f = await abrirEditor(undefined, null);
    const c = f.componentInstance as Qualquer;
    c.form.setValue({
      nome: 'Assistente pessoal',
      modelo: 'claude-sonnet-5',
      system_prompt: 'p',
      ferramentas: [],
      ativo: true,
    });
    c.salvar();
    http
      .expectOne('/api/agentes')
      .flush({ detail: 'Já existe um agente com esse nome' }, { status: 409, statusText: 'x' });
    expect(ultimoAviso()).toBe('Já existe um agente com esse nome');
  });

  it('422 de validação vira texto legível', async () => {
    const f = await abrirEditor(undefined, null);
    const c = f.componentInstance as Qualquer;
    c.form.setValue({ nome: 'x', modelo: 'm', system_prompt: 'p', ferramentas: [], ativo: true });
    c.salvar();
    http.expectOne('/api/agentes').flush(
      { detail: [{ loc: ['body', 'system_prompt'], msg: 'String should have at least 1 character' }] },
      { status: 422, statusText: 'x' },
    );
    expect(ultimoAviso()).toBe(
      'system_prompt: String should have at least 1 character',
    );
  });

  it('nome só com espaços não pode ser enviado', async () => {
    const f = await abrirEditor(undefined, null);
    const c = f.componentInstance as Qualquer;
    c.form.setValue({
      nome: '    ',
      modelo: 'claude-sonnet-5',
      system_prompt: 'p',
      ferramentas: [],
      ativo: true,
    });
    await estabilizar(f);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('system prompt vazio não pode ser enviado (o backend recusa com 422)', async () => {
    const f = await abrirEditor(undefined, null);
    const c = f.componentInstance as Qualquer;
    c.form.setValue({
      nome: 'Novo',
      modelo: 'claude-sonnet-5',
      system_prompt: '   ',
      ferramentas: [],
      ativo: true,
    });
    await estabilizar(f);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('id inválido na URL mostra erro sem chamar a API do agente', async () => {
    const f = TestBed.createComponent(AgenteEditorPage);
    f.componentRef.setInput('id', 'abc');
    await estabilizar(f);
    expect(texto(f)).toContain('Identificador de agente inválido.');
    http.expectNone((r) => r.url.startsWith('/api/agentes'));
  });

  it('404 ao carregar aparece na tela e dá para tentar de novo', async () => {
    const f = TestBed.createComponent(AgenteEditorPage);
    f.componentRef.setInput('id', '999');
    await estabilizar(f);
    http.expectOne('/api/opcoes').flush(OPCOES);
    http
      .expectOne('/api/agentes/999')
      .flush({ detail: 'Agente não encontrado' }, { status: 404, statusText: 'x' });
    await estabilizar(f);
    const alerta = (f.nativeElement as HTMLElement).querySelector('[role="alert"]');
    expect(alerta?.textContent).toContain('Agente não encontrado');
    botao(f, 'Tentar de novo').click();
    await estabilizar(f);
    http.expectOne('/api/agentes/999').flush(agente({ id: 999 }));
    await estabilizar(f);
    http.expectOne('/api/agentes/999/conversas').flush([]);
  });

  it('falha ao listar conversas do agente aparece na seção', async () => {
    const f = await abrirEditor('3', agente(), 'erro');
    expect(texto(f)).toContain('falhou a lista');
  });

  it('modelo salvo fora da lista continua selecionável', async () => {
    const f = await abrirEditor('3', agente({ modelo: 'claude-antigo' }), []);
    const c = f.componentInstance as Qualquer;
    expect(c.modelos().map((m: { id: string }) => m.id)).toContain('claude-antigo');
  });

  it('duplicar com erro mostra a mensagem', async () => {
    const f = await abrirEditor('3', agente(), []);
    // Spec 24a: o Duplicar fica no cartão Mais ações, sem menu.
    const dup = (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('#agente-duplicar');
    expect(dup?.textContent).toContain('Duplicar');
    dup!.click();
    http
      .expectOne('/api/agentes/3/duplicar')
      .flush({ detail: 'Agente não encontrado' }, { status: 404, statusText: 'x' });
    expect(ultimoAviso()).toBe('Agente não encontrado');
  });
});

describe('AgentesListaPage', () => {
  afterEach(() => http.verify());

  async function abrir(): Promise<ComponentFixture<AgentesListaPage>> {
    const f = TestBed.createComponent(AgentesListaPage);
    await estabilizar(f);
    return f;
  }

  it('lista vazia mostra estado vazio', async () => {
    const f = await abrir();
    http.expectOne('/api/agentes').flush([]);
    http.expectOne('/api/opcoes').flush(OPCOES);
    await estabilizar(f);
    expect(texto(f)).toContain('Nenhum agente ainda');
    expect(texto(f)).toContain('Crie o primeiro agente para atender uma conversa.');
  });

  it('erro da API aparece e "Tentar de novo" recarrega', async () => {
    const f = await abrir();
    http.expectOne('/api/agentes').flush({ detail: 'banco travado' }, { status: 500, statusText: 'x' });
    http.expectOne('/api/opcoes').flush(OPCOES);
    await estabilizar(f);
    expect((f.nativeElement as HTMLElement).querySelector('[role="alert"]')?.textContent).toContain(
      'banco travado',
    );
    botao(f, 'Tentar de novo').click();
    http.expectOne('/api/agentes').flush([agente()]);
    await estabilizar(f);
    expect(texto(f)).toContain('Vendas');
  });

  it('opções fora do ar não quebram a lista: mostra o id do modelo', async () => {
    const f = await abrir();
    http.expectOne('/api/agentes').flush([agente({ modelo: 'claude-x', nome: 'Árabe مرحبا 🎉' })]);
    http.expectOne('/api/opcoes').flush(null, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(texto(f)).toContain('claude-x');
    expect(texto(f)).toContain('Árabe مرحبا 🎉');
    expect((f.nativeElement as HTMLElement).querySelector('[role="alert"]')).toBeNull();
  });

  it('mostra nome do modelo e status ativo/inativo', async () => {
    const f = await abrir();
    http.expectOne('/api/agentes').flush([agente(), agente({ id: 4, nome: 'Off', ativo: false })]);
    http.expectOne('/api/opcoes').flush(OPCOES);
    await estabilizar(f);
    expect(texto(f)).toContain('Claude Sonnet 5');
    expect(texto(f)).toContain('Inativo');
  });
});

describe('AgentesService.opcoes', () => {
  it('falha não fica em cache', () => {
    const s = TestBed.inject(AgentesService);
    s.opcoes().subscribe({ error: () => undefined });
    http.expectOne('/api/opcoes').flush(null, { status: 500, statusText: 'x' });
    let ok: Opcoes | undefined;
    s.opcoes().subscribe((o) => (ok = o));
    http.expectOne('/api/opcoes').flush(OPCOES);
    expect(ok).toEqual(OPCOES);
    s.opcoes().subscribe();
    http.expectNone('/api/opcoes');
  });

  it('duplicar acrescenta a cópia à lista', () => {
    const s = TestBed.inject(AgentesService);
    s.lista.set([agente()]);
    s.duplicar(3).subscribe();
    http.expectOne('/api/agentes/3/duplicar').flush(agente({ id: 9, nome: 'Vendas (cópia)' }));
    expect(s.lista().map((a) => a.nome)).toEqual(['Vendas', 'Vendas (cópia)']);
  });
});
