// Spec 12 (painel): IA na nuvem. Configuração do número com provedor empresa (a tela de antes, sem
// chamar /custos nem /api/opcoes) e nuvem (seção "IA na nuvem" com contadores, aviso de base vazia,
// modelo, custos e erro do custo), selo do provedor na sombra e o rótulo de limite_custo na conversa.
// API sempre simulada (HttpTestingController).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import {
  ConfigAtendimento,
  CustosNumero,
  DetalheAtendimento,
  EventoAtendimento,
  Numero,
  ResumoSugestoes,
  Sugestao,
} from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Confirmacao } from '../shared/confirmacao';
import { AtendimentoConversaPage, MOTIVOS_DO_SISTEMA } from './atendimento-conversa.page';
import { LIMITES_IA, ROTULO_PROVEDOR } from './atendimento.service';
import { ConfigNumeroPage } from '../test/harness-config-numero';
import { SombraPage } from './sombra.page';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'sombra',
    agente_id: null,
    limite_diario_usd: 1,
    agrupamento_s: 8,
    carencia_s: 120,
    retorno_ia_min: 30,
    horario_json: '{}',
    fuso: 'America/Sao_Paulo',
    max_respostas_hora: 30,
    max_turnos_ia: 12,
    grupo_interno_jid: null,
    alerta_sem_resposta_min: 10,
    mensagem_transferencia: 'Vou chamar um atendente para te ajudar, só um momento.',
    atualizado_em: '2026-10-16T09:00:00',
    endpoint_configurado: true,
    ...extra,
  };
}

function nuvem(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return config({
    provedor: 'nuvem',
    provedor_configurado: true,
    endpoint_configurado: true,
    ia_instrucoes: null,
    ia_base: null,
    ia_modelo: null,
    ...extra,
  });
}

const CUSTOS: CustosNumero = {
  provedor: 'nuvem',
  hoje: 0.3,
  ultimos_30_dias: 12.5,
  desde: '2026-09-17',
};
const OPCOES = {
  modelos: [
    { id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' },
    { id: 'claude-haiku-4-5', nome: 'Claude Haiku 4.5' },
  ],
  ferramentas: [],
  tipos_destino: [],
};

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

let http: HttpTestingController;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function custosPedidos(id = 2): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${id}/custos`);
}

function opcoesPedidos(): TestRequest[] {
  return http.match((r) => r.url === '/api/opcoes');
}

interface Respostas {
  custos?: CustosNumero | 'erro' | 'pendente' | 401;
  opcoes?: typeof OPCOES | 'erro';
}

async function abrir(
  c: ConfigAtendimento,
  resp: Respostas = {},
): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja')]));
  http
    .expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/config`)
    .flush(c);
  http
    .expectOne((r) => r.method === 'GET' && r.url === `${BASE}/numeros/${c.numero_id}/bloqueios`)
    .flush([]);
  await bombear(f);
  if (c.provedor === 'nuvem') {
    const op = resp.opcoes ?? OPCOES;
    for (const r of opcoesPedidos()) {
      if (op === 'erro') r.flush({ detail: 'falhou' }, { status: 500, statusText: 'x' });
      else r.flush(op);
    }
    const cu = resp.custos ?? CUSTOS;
    if (cu !== 'pendente') {
      for (const r of custosPedidos(c.numero_id)) {
        if (cu === 'erro') r.flush({ detail: 'banco ocupado' }, { status: 500, statusText: 'x' });
        else if (cu === 401) r.flush({ detail: 'expirado' }, { status: 401, statusText: 'x' });
        else r.flush(cu);
      }
    }
    await bombear(f);
  }
  return f;
}

function area(f: ComponentFixture<unknown>, id: string): HTMLTextAreaElement {
  const a = el(f).querySelector<HTMLTextAreaElement>(`#${id}`);
  if (!a) throw new Error(`#${id} não encontrado`);
  return a;
}

function digitar(f: ComponentFixture<unknown>, id: string, valor: string): void {
  const a = area(f, id);
  a.value = valor;
  a.dispatchEvent(new Event('input'));
}

function titulos(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('h3, h4')).map(texto);
}

function contador(f: ComponentFixture<unknown>, id: string): string {
  const label = el(f).querySelector(`label[for="${id}"]`)!;
  return texto(label.parentElement!.querySelector('span'));
}

async function salvar(f: ComponentFixture<unknown>): Promise<TestRequest[]> {
  el(f)
    .querySelector<HTMLFormElement>('form')!
    .dispatchEvent(new Event('submit', { cancelable: true }));
  await bombear(f);
  return http.match((r) => r.method === 'PUT' && r.url === `${BASE}/numeros/2/config`);
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: { perguntar: vi.fn() } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
// Provedor empresa: a tela de antes
// -------------------------------------------------------------------------------------------

describe('Spec 12: configuração com o provedor empresa', () => {
  for (const [nome, c] of [
    ['provedor empresa', config({ provedor: 'empresa', provedor_configurado: true })],
    ['backend anterior (sem provedor)', config()],
  ] as const) {
    it(`CA12.11 ${nome}: sem a seção, sem /custos nem /api/opcoes`, async () => {
      const f = await abrir(c);
      expect(titulos(f)).not.toContain('IA');
      expect(titulos(f)).not.toContain('Custos da IA');
      expect(el(f).querySelector('#config-ia_instrucoes')).toBeNull();
      expect(el(f).querySelector('#config-ia_base')).toBeNull();
      expect(el(f).querySelector('#config-ia_modelo')).toBeNull();
      expect(texto(el(f))).not.toContain('Anthropic');
      expect(custosPedidos()).toEqual([]);
      expect(opcoesPedidos()).toEqual([]);
      f.destroy();
    });
  }

  it('salvar no empresa nunca manda os campos ia_*, mesmo com valores gravados', async () => {
    const f = await abrir(
      config({
        provedor: 'empresa',
        ia_base: 'BASE',
        ia_instrucoes: 'X',
        ia_modelo: 'claude-sonnet-5',
      }),
    );
    const [put] = await salvar(f);
    expect(Object.keys(put.request.body as object).filter((k) => k.startsWith('ia_'))).toEqual([]);
    put.flush(config());
    f.destroy();
  });

  it('empresa sem endpoint: a mensagem de antes, citando o endpoint', async () => {
    const f = await abrir(
      config({ provedor: 'empresa', provedor_configurado: false, endpoint_configurado: false }),
    );
    expect(texto(el(f))).toContain('a IA não está configurada no servidor');
    expect(texto(el(f))).not.toContain('Custos da IA');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
// Provedor nuvem
// -------------------------------------------------------------------------------------------

describe('Spec 12: seção "IA na nuvem" (provedor nuvem)', () => {
  it('CA12.11 mostra a seção, o apoio da Anthropic e os custos formatados', async () => {
    const f = await abrir(nuvem({ ia_instrucoes: 'Seja cordial', ia_base: 'Abrimos às 8h' }));
    expect(titulos(f)).toContain('IA');
    expect(titulos(f)).toContain('Custos da IA');
    expect(area(f, 'config-ia_instrucoes').value).toBe('Seja cordial');
    expect(area(f, 'config-ia_base').value).toBe('Abrimos às 8h');
    expect(texto(el(f))).toContain('Anthropic');
    expect(texto(el(f).querySelector('[data-custo="hoje"]'))).toBe('R$ 1,65');
    expect(texto(el(f).querySelector('[data-custo="30-dias"]'))).toBe('R$ 68,75');
    // Uma chamada de cada, só para o número da tela
    expect(custosPedidos()).toEqual([]);
    expect(opcoesPedidos()).toEqual([]);
    f.destroy();
  });

  it('contadores de caracteres acompanham o que é digitado (contando como o servidor: aparado)', async () => {
    const f = await abrir(nuvem({ ia_instrucoes: 'abc' }));
    expect(contador(f, 'config-ia_instrucoes')).toBe(`3/${LIMITES_IA.instrucoes}`);
    expect(contador(f, 'config-ia_base')).toBe(`0/${LIMITES_IA.base}`);
    digitar(f, 'config-ia_base', '  😀 ação  ');
    await bombear(f);
    expect(contador(f, 'config-ia_base')).toBe(`6/${LIMITES_IA.base}`);
    f.destroy();
  });

  it('base vazia (ou só espaços) mostra o aviso; com texto, some', async () => {
    const f = await abrir(nuvem({ ia_base: null }));
    expect(el(f).querySelector('#config-ia_base-vazia')).not.toBeNull();
    digitar(f, 'config-ia_base', '    ');
    await bombear(f);
    expect(el(f).querySelector('#config-ia_base-vazia')).not.toBeNull();
    digitar(f, 'config-ia_base', 'Horário: 8h às 18h');
    await bombear(f);
    expect(el(f).querySelector('#config-ia_base-vazia')).toBeNull();
    f.destroy();
  });

  it('acima do limite: erro no campo, aria-invalid e nada é enviado', async () => {
    const f = await abrir(nuvem());
    digitar(f, 'config-ia_base', 'x'.repeat(LIMITES_IA.base + 1));
    digitar(f, 'config-ia_instrucoes', 'i'.repeat(LIMITES_IA.instrucoes + 1));
    await bombear(f);
    expect(area(f, 'config-ia_base').getAttribute('aria-invalid')).toBe('true');
    expect(area(f, 'config-ia_instrucoes').getAttribute('aria-invalid')).toBe('true');
    expect(el(f).querySelector('#config-ia_base-erro')).not.toBeNull();
    expect(el(f).querySelector('#config-ia_instrucoes-erro')).not.toBeNull();
    expect(area(f, 'config-ia_base').getAttribute('aria-describedby')).toContain(
      'config-ia_base-erro',
    );
    expect(await salvar(f)).toEqual([]);
    f.destroy();
  });

  it('no limite exato (30000 e 4000) salva', async () => {
    const f = await abrir(nuvem());
    digitar(f, 'config-ia_base', 'x'.repeat(LIMITES_IA.base));
    digitar(f, 'config-ia_instrucoes', 'i'.repeat(LIMITES_IA.instrucoes));
    await bombear(f);
    const [put] = await salvar(f);
    const corpo = put.request.body as Record<string, unknown>;
    expect((corpo['ia_base'] as string).length).toBe(LIMITES_IA.base);
    expect((corpo['ia_instrucoes'] as string).length).toBe(LIMITES_IA.instrucoes);
    put.flush(nuvem());
    f.destroy();
  });

  it('CAU5.14.2 com ia_editavel_aqui falso: instruções e base só leitura e o salvar nunca as manda', async () => {
    const f = await abrir(nuvem({ ia_instrucoes: 'Seja cordial', ia_base: 'Abrimos às 8h', ia_modelo: 'claude-haiku-4-5', ia_editavel_aqui: false }));
    expect(el(f).querySelector('#config-ia_instrucoes')).toBeNull();
    expect(el(f).querySelector('#config-ia_base')).toBeNull();
    expect(texto(el(f).querySelector('[data-texto="instrucoes"]'))).toBe('Seja cordial');
    expect(el(f).querySelector('[data-editar-no-configurar]')).not.toBeNull();
    const select = el(f).querySelector<HTMLSelectElement>('#config-ia_modelo')!;
    select.value = '';
    select.dispatchEvent(new Event('change'));
    await bombear(f);
    const [put] = await salvar(f);
    const corpo = put.request.body as Record<string, unknown>;
    expect(Object.keys(corpo)).not.toContain('ia_instrucoes');
    expect(Object.keys(corpo)).not.toContain('ia_base');
    put.flush(nuvem({ ia_editavel_aqui: false }));
    f.destroy();
  });

  it('CAU5.14.2 com ia_editavel_aqui verdadeiro ou ausente (a instalação, ou o painel do cliente desligado): editável como antes', async () => {
    for (const extra of [{ ia_editavel_aqui: true }, {}]) {
      const f = await abrir(nuvem({ ia_instrucoes: 'Seja cordial', ...extra }));
      expect(area(f, 'config-ia_instrucoes').value).toBe('Seja cordial');
      expect(el(f).querySelector('[data-textos-so-leitura]')).toBeNull();
      f.destroy();
    }
  });

  it('salvar manda só os campos ia_* alterados, aparados; esvaziar manda ""; modelo padrão vira null', async () => {
    const f = await abrir(
      nuvem({ ia_instrucoes: 'velhas', ia_base: 'BASE', ia_modelo: 'claude-haiku-4-5' }),
    );
    // Sem mudança: nada da IA vai
    let [put] = await salvar(f);
    expect(Object.keys(put.request.body as object).filter((k) => k.startsWith('ia_'))).toEqual([]);
    put.flush(nuvem({ ia_instrucoes: 'velhas', ia_base: 'BASE', ia_modelo: 'claude-haiku-4-5' }));
    await bombear(f);
    digitar(f, 'config-ia_instrucoes', '  novas 😀  ');
    digitar(f, 'config-ia_base', '   ');
    const select = el(f).querySelector<HTMLSelectElement>('#config-ia_modelo')!;
    select.value = '';
    select.dispatchEvent(new Event('change'));
    await bombear(f);
    [put] = await salvar(f);
    const corpo = put.request.body as Record<string, unknown>;
    expect(corpo['ia_instrucoes']).toBe('novas 😀');
    expect(corpo['ia_base']).toBe('');
    expect(corpo['ia_modelo']).toBeNull();
    put.flush(nuvem({ ia_instrucoes: 'novas 😀' }));
    f.destroy();
  });

  it('modelo: select com o padrão e a lista de /api/opcoes; o atual fora da lista aparece como indisponível', async () => {
    const f = await abrir(nuvem({ ia_modelo: 'claude-antigo-1' }));
    const opcoes = Array.from(
      el(f).querySelectorAll<HTMLOptionElement>('#config-ia_modelo option'),
    ).map((o) => [o.value, texto(o)]);
    expect(opcoes).toEqual([
      ['', 'Modelo padrão'],
      ['claude-antigo-1', 'claude-antigo-1 (indisponível)'],
      ['claude-sonnet-5', 'Claude Sonnet 5'],
      ['claude-haiku-4-5', 'Claude Haiku 4.5'],
    ]);
    expect(el(f).querySelector<HTMLSelectElement>('#config-ia_modelo')!.value).toBe(
      'claude-antigo-1',
    );
    f.destroy();
  });

  it('modelo: /api/opcoes fora do ar deixa o padrão (e o atual), sem travar a tela', async () => {
    const f = await abrir(nuvem({ ia_modelo: 'claude-sonnet-5' }), { opcoes: 'erro' });
    const valores = Array.from(
      el(f).querySelectorAll<HTMLOptionElement>('#config-ia_modelo option'),
    ).map((o) => o.value);
    expect(valores).toEqual(['', 'claude-sonnet-5']);
    expect(el(f).querySelector('#config-ia_base')).not.toBeNull();
    f.destroy();
  });

  it('modelo: /api/opcoes com resposta malformada não quebra', async () => {
    const f = await abrir(nuvem(), { opcoes: { modelos: null } as unknown as typeof OPCOES });
    const valores = Array.from(
      el(f).querySelectorAll<HTMLOptionElement>('#config-ia_modelo option'),
    ).map((o) => o.value);
    expect(valores).toEqual(['']);
    f.destroy();
  });

  it('CAU5.15.8 o gasto vem em reais pela cotação que a tela Custos guardou (a mesma da ficha)', async () => {
    localStorage.setItem('assistente.cotacao_usd_brl', '6');
    const f = await abrir(nuvem());
    expect(texto(el(f).querySelector('[data-custo="hoje"]'))).toBe('R$ 1,80');
    expect(texto(el(f).querySelector('[data-custo="30-dias"]'))).toBe('R$ 75,00');
    expect(texto(el(f))).not.toContain('US$');
    f.destroy();
    localStorage.removeItem('assistente.cotacao_usd_brl');
  });

  it('custos: erro aparece no bloco (role=alert) e o resto da tela segue', async () => {
    const f = await abrir(nuvem(), { custos: 'erro' });
    const alerta = Array.from(el(f).querySelectorAll('[role="alert"]')).map(texto);
    expect(alerta.some((t) => t.includes('banco ocupado'))).toBe(true);
    expect(el(f).querySelector('[data-custo="hoje"]')).toBeNull();
    expect(el(f).querySelector('#config-ia_base')).not.toBeNull();
    const [put] = await salvar(f);
    expect(put).toBeDefined();
    put.flush(nuvem());
    f.destroy();
  });

  it('custos: enquanto carrega, mostra "Carregando"', async () => {
    const f = await abrir(nuvem(), { custos: 'pendente' });
    expect(texto(el(f))).toContain('Carregando o gasto');
    custosPedidos().forEach((r) => r.flush({ ...CUSTOS, hoje: 0, ultimos_30_dias: 0 }));
    await bombear(f);
    expect(texto(el(f).querySelector('[data-custo="hoje"]'))).toBe('R$ 0,00');
    f.destroy();
  });

  it('custos: 401 limpa o token e vai para o login', async () => {
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    const f = await abrir(nuvem(), { custos: 401 });
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(navegar).toHaveBeenCalledWith(['/login'], expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }));
    f.destroy();
  });

  it('nuvem sem chave: a mensagem cita a IA, não o endpoint', async () => {
    const f = await abrir(nuvem({ provedor_configurado: false, endpoint_configurado: false }));
    const t = texto(el(f));
    expect(t).toContain('a IA não está configurada no servidor');
    expect(t).not.toContain('endpoint da empresa não configurado no servidor');
    // Spec 20 (CA20.18): o alerta não cita variável de ambiente
    expect(t).not.toContain('ANTHROPIC_API_KEY');
    // O alerta aparece na nuvem (o modo é sombra), cita a IA na nuvem e é um role="status"
    const alerta = el(f).querySelector('#config-modo-sem-endpoint');
    expect(alerta).not.toBeNull();
    expect(alerta!.getAttribute('role')).toBe('status');
    expect(texto(alerta)).toContain('sem a IA configurada no servidor');
    expect(texto(alerta)).not.toContain('endpoint da empresa');
    expect(texto(alerta)).not.toMatch(/[A-Z]+_[A-Z_]+/);
    const sufixos = Array.from(
      el(f).querySelectorAll<HTMLOptionElement>('#config-modo option'),
    ).map(texto);
    expect(
      sufixos.filter((s) => s.includes('(IA não configurada)')).length,
    ).toBeGreaterThan(0);
    f.destroy();
  });

  it('provedor_configurado tem prioridade sobre o sinônimo endpoint_configurado', async () => {
    const f = await abrir(nuvem({ provedor_configurado: false, endpoint_configurado: true }));
    expect(texto(el(f))).toContain('a IA não está configurada no servidor');
    f.destroy();
  });

  it('nenhum texto da tela cita o fornecedor da conexão com o WhatsApp', async () => {
    const f = await abrir(nuvem({ provedor_configurado: false, endpoint_configurado: false }));
    expect(texto(el(f))).not.toMatch(/evolution|manager/i);
    const atributos = Array.from(el(f).querySelectorAll('*')).flatMap((e) =>
      ['title', 'aria-label', 'placeholder'].map((a) => e.getAttribute(a) ?? ''),
    );
    expect(atributos.filter((a) => /evolution|manager/i.test(a))).toEqual([]);
    f.destroy();
  });

  it('todo id citado nos aria-describedby da seção existe', async () => {
    const f = await abrir(nuvem());
    const quebrados = Array.from(el(f).querySelectorAll('[aria-describedby]'))
      .flatMap((e) => (e.getAttribute('aria-describedby') ?? '').split(/\s+/).filter(Boolean))
      .filter((id) => !document.getElementById(id));
    expect(quebrados).toEqual([]);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
// Sombra: selo do provedor
// -------------------------------------------------------------------------------------------

function sugestao(id: number, extra: Partial<Sugestao> = {}): Sugestao {
  return {
    id,
    conversa_id: 10 + id,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    nome_cliente: `Cliente ${id}`,
    telefone: '5542999990001',
    mensagens_cliente: ['quero ver meu pedido'],
    acao: 'responder',
    mensagens: ['Olá! Já vejo isso.'],
    motivo: null,
    mensagem_cliente: null,
    erro: null,
    http_status: 200,
    duracao_ms: 4200,
    iniciado_em: '2026-10-16T14:30:00',
    concluido_em: '2026-10-16T14:30:04',
    resposta_atendente: null,
    respondida_em: null,
    avaliacao: null,
    avaliacao_nota: null,
    ...extra,
  };
}

const RESUMO: ResumoSugestoes = {
  total: 3,
  responder: 3,
  nao_responder: 0,
  transferir: 0,
  falhas: 0,
  avaliadas: 0,
  boa: 0,
  aceitavel: 0,
  ruim: 0,
  duracao_media_ms: 1000,
};

async function abrirSombra(lista: Sugestao[]): Promise<ComponentFixture<SombraPage>> {
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush([numero(2, 'João - Vendas')]));
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/sugestoes`).flush(lista);
  http.match((r) => r.url === `${BASE}/sugestoes/resumo`).forEach((r) => r.flush(RESUMO));
  await bombear(f);
  return f;
}

describe('Spec 12: selo do provedor na sombra', () => {
  it('CA12.11 cada sugestão mostra "Empresa" ou "Nuvem"; sem o campo (backend anterior), sem selo', async () => {
    const f = await abrirSombra([
      sugestao(1, { provedor: 'nuvem' }),
      sugestao(2, { provedor: 'empresa' }),
      sugestao(3),
    ]);
    const selos = Array.from(el(f).querySelectorAll<HTMLElement>('[data-provedor]'));
    expect(selos.map((s) => [s.getAttribute('data-provedor'), texto(s)])).toEqual([
      ['nuvem', `Respondida por: ${ROTULO_PROVEDOR.nuvem}`],
      ['empresa', `Respondida por: ${ROTULO_PROVEDOR.empresa}`],
    ]);
    expect(ROTULO_PROVEDOR).toEqual({ empresa: 'Empresa', nuvem: 'Nuvem' });
    f.destroy();
  });

  it('valor desconhecido de provedor aparece como veio, sem quebrar', async () => {
    const f = await abrirSombra([sugestao(1, { provedor: 'outro' as unknown as 'nuvem' })]);
    const [selo] = Array.from(el(f).querySelectorAll<HTMLElement>('[data-provedor]'));
    expect(texto(selo)).toContain('outro');
    f.destroy();
  });

  it('lista vazia: sem selo e sem erro', async () => {
    const f = await abrirSombra([]);
    expect(el(f).querySelectorAll('[data-provedor]').length).toBe(0);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
// Conversa: rótulo de limite_custo
// -------------------------------------------------------------------------------------------

function evento(id: number, extra: Partial<EventoAtendimento> = {}): EventoAtendimento {
  return {
    id,
    tipo: 'estado_alterado',
    de: 'ia',
    para: 'humano',
    origem: 'sistema',
    dados: { motivo: 'limite_custo' },
    criado_em: '2026-10-16T09:00:00',
    ...extra,
  };
}

function detalhe(extra: Partial<DetalheAtendimento> = {}): DetalheAtendimento {
  return {
    conversa_id: 10,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: '5542999990010@s.whatsapp.net',
    nome: 'Maria',
    estado: 'humano',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:03:00',
    bloqueado: false,
    ultima_mensagem: 'oi',
    mensagens: [],
    eventos: [],
    pedidos: [],
    aguardando_humano_desde: '2026-10-16T09:00:00',
    motivo_transferencia: null,
    ...extra,
  };
}

describe('Spec 12: limite_custo na conversa', () => {
  it('a transferência pelo sistema por limite_custo aparece com o texto, não com o código', async () => {
    expect(MOTIVOS_DO_SISTEMA['limite_custo']).toBe('limite de custo do dia');
    const f = TestBed.createComponent(AtendimentoConversaPage);
    f.componentRef.setInput('id', 10);
    await bombear(f);
    http
      .expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/10`)
      .flush(detalhe({ motivo_transferencia: 'limite_custo', eventos: [evento(1)] }));
    await bombear(f);
    const t = texto(el(f));
    expect(t).toContain('Transferida pelo sistema: limite de custo do dia');
    expect(t).not.toContain('limite_custo');
    f.destroy();
  });
});
