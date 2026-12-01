// QA spec 05 (painel), tentando quebrar: 401 nas rotas novas leva ao login e limpa o token,
// conteúdo hostil nas sugestões (HTML, RTL, emoji) vira texto, nota com emoji contada como o
// servidor conta, erro ao carregar mais, e a configuração de um número que já está em sombra quando
// o endpoint sai do servidor. API sempre simulada (HttpTestingController).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConfigAtendimento, Numero, ResumoSugestoes, Sugestao } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { ConfigNumeroPage, enviarFormDoTeste } from '../test/harness-config-numero';
import { erroDoDia, lerHorario, montarHorario } from './horario';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, PAGINA_SUGESTOES, SombraService } from './sombra.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/sugestoes';
const BASE_NUM = '/api/atendimento/numeros';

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

function resumo(): ResumoSugestoes {
  return {
    total: 1, responder: 1, nao_responder: 0, transferir: 0, falhas: 0,
    avaliadas: 0, boa: 0, aceitavel: 0, ruim: 0, duracao_media_ms: 1000,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id, instancia: `atend-${id}`, apelido, telefone: null, status: 'conectado', status_em: null,
    principal: false, ativo: true, destino_padrao: null, conversas: 0,
  };
}

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2, modo: 'desligado', agente_id: null, limite_diario_usd: 1, agrupamento_s: 8, carencia_s: 120,
    retorno_ia_min: 30, horario_json: '{}', fuso: 'America/Sao_Paulo', max_respostas_hora: 30, max_turnos_ia: 12,
    grupo_interno_jid: null, alerta_sem_resposta_min: 10,
    mensagem_transferencia: 'Vou chamar um atendente para te ajudar, só um momento.',
    atualizado_em: '2026-10-16T09:00:00', endpoint_configurado: true, ...extra,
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

function cartoes(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('ul[aria-label="Sugestões"] > li > article'));
}

function botaoEm(dentro: ParentNode, rotulo: string): HTMLButtonElement {
  const b = Array.from(dentro.querySelectorAll<HTMLButtonElement>('button')).find(
    (x) => texto(x) === rotulo || x.getAttribute('aria-label') === rotulo,
  );
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

async function abrirSombra(lista: Sugestao[]) {
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush([numero(2, 'João - Vendas')]));
  http.expectOne((r) => r.method === 'GET' && r.url === BASE).flush(lista);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/resumo`).flush(resumo());
  await bombear(f);
  return f;
}

async function abrirConfig(c: ConfigAtendimento): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja')]));
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE_NUM}/${c.numero_id}/config`).flush(c);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE_NUM}/${c.numero_id}/bloqueios`).flush([]);
  await bombear(f);
  return f;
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
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('QA spec 05: 401 nas rotas novas', () => {
  it('401 na lista de sugestões: limpa o token e vai para o login', async () => {
    const router = TestBed.inject(Router);
    const navegar = vi.spyOn(router, 'navigate');
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush([]));
    const lista = http.expectOne((r) => r.method === 'GET' && r.url === BASE);
    expect(lista.request.headers.get('Authorization')).toBe('Bearer tok');
    lista.flush({ detail: 'Token inválido' }, { status: 401, statusText: 'x' });
    http.match((r) => r.url === `${BASE}/resumo`).forEach((r) => r.flush({}, { status: 401, statusText: 'x' }));
    await bombear(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(navegar).toHaveBeenCalledWith(['/login'], expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }));
    f.destroy();
  });

  it('401 ao avaliar: limpa o token e vai para o login', async () => {
    const f = await abrirSombra([sugestao(1)]);
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    botaoEm(cartoes(f)[0], 'Boa').click();
    await bombear(f);
    http.expectOne((x) => x.method === 'POST').flush({ detail: 'expirado' }, { status: 401, statusText: 'x' });
    await bombear(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(navegar).toHaveBeenCalledWith(['/login'], expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }));
    f.destroy();
  });

  it('401 ao salvar a config: limpa o token e vai para o login', async () => {
    const f = await abrirConfig(config());
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    enviarFormDoTeste(el(f));
    await bombear(f);
    http.expectOne((r) => r.method === 'PUT').flush({}, { status: 401, statusText: 'x' });
    await bombear(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(navegar).toHaveBeenCalledWith(['/login'], expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }));
    f.destroy();
  });
});

describe('QA spec 05: conteúdo hostil nas sugestões', () => {
  it('HTML, RTL, emoji e \\u0000 viram texto; nenhum elemento injetado', async () => {
    const hostil = '<img src=x onerror="window.__xss=1"><script>window.__xss=2</script>';
    const f = await abrirSombra([
      sugestao(1, {
        nome_cliente: `<b>${hostil}</b>`,
        mensagens_cliente: [hostil, 'مرحبا ‮abc', 'nul\u0000x 👩‍👩‍👧'],
        mensagens: [hostil, '*negrito* 😀'],
        resposta_atendente: hostil,
      }),
      sugestao(2, { acao: 'transferir', mensagens: [], motivo: hostil, mensagem_cliente: hostil }),
      sugestao(3, { acao: null, mensagens: [], erro: '<i>interno</i>', http_status: null, duracao_ms: null }),
    ]);
    const raiz = el(f);
    expect(raiz.querySelector('ul[aria-label="Sugestões"] img')).toBeNull();
    expect(raiz.querySelector('ul[aria-label="Sugestões"] script')).toBeNull();
    expect(raiz.querySelector('ul[aria-label="Sugestões"] b')).toBeNull();
    // Spec 21: os únicos <i> são os ícones (i.pi aria-hidden) das tags
    expect(raiz.querySelector('ul[aria-label="Sugestões"] i:not(.pi[aria-hidden="true"])')).toBeNull();
    expect((window as unknown as { __xss?: number }).__xss).toBeUndefined();
    const [c1, c2, c3] = cartoes(f);
    expect(c1.querySelector('[data-coluna="cliente"]')!.textContent).toContain(hostil);
    expect(c1.querySelector('[data-coluna="cliente"]')!.textContent).toContain('👩‍👩‍👧');
    expect(c1.querySelector('[data-coluna="atendente"]')!.textContent).toContain(hostil);
    expect(texto(c2.querySelector('[data-coluna="empresa"] .otz-tag'))).toBe('Transferiria');
    expect(texto(c2.querySelector('[data-coluna="empresa"]'))).toContain(`Motivo: ${hostil}`);
    expect(texto(c3.querySelector('[data-coluna="empresa"]'))).toContain('Falhou: <i>interno</i>');
    f.destroy();
  });

  it('nome do cliente vazio usa "Sem nome" e o grupo de avaliação cai no telefone', async () => {
    const f = await abrirSombra([sugestao(1, { nome_cliente: null })]);
    const [c] = cartoes(f);
    expect(texto(c.querySelector('h2'))).toBe('Sem nome');
    expect(c.querySelector('[role="group"]')!.getAttribute('aria-label')).toContain('42 99999-0001');
    f.destroy();
  });
});

describe('QA spec 05: nota da avaliação', () => {
  it('nota com 1.000 emojis cabe no limite do servidor (1.000 caracteres): avaliação habilitada', async () => {
    const f = await abrirSombra([sugestao(1)]);
    const campo = el(f).querySelector<HTMLInputElement>('#sugestao-1-nota')!;
    // O servidor (Python) conta 1.000 caracteres; em UTF-16 são 2.000 unidades
    campo.value = '😀'.repeat(1000);
    campo.dispatchEvent(new Event('input'));
    await bombear(f);
    expect(campo.getAttribute('aria-invalid')).toBeNull();
    expect(botaoEm(cartoes(f)[0], 'Boa').disabled).toBe(false);
    botaoEm(cartoes(f)[0], 'Boa').click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST');
    expect(r.request.body).toEqual({ avaliacao: 'boa', nota: '😀'.repeat(1000) });
    r.flush(sugestao(1, { avaliacao: 'boa', avaliacao_nota: '😀'.repeat(1000) }));
    await bombear(f);
    http.match((x) => x.url === `${BASE}/resumo`).forEach((x) => x.flush(resumo()));
    f.destroy();
  });

  it('nota só com espaços vai como null', async () => {
    const f = await abrirSombra([sugestao(1)]);
    const campo = el(f).querySelector<HTMLInputElement>('#sugestao-1-nota')!;
    campo.value = '   \t  ';
    campo.dispatchEvent(new Event('input'));
    await bombear(f);
    botaoEm(cartoes(f)[0], 'Ruim').click();
    await bombear(f);
    expect(http.expectOne((x) => x.method === 'POST').request.body).toEqual({ avaliacao: 'ruim', nota: null });
    f.destroy();
  });
});

describe('QA spec 05: carregar mais', () => {
  it('erro ao carregar mais mantém a lista e mostra o erro; o botão volta', async () => {
    const pagina = Array.from({ length: PAGINA_SUGESTOES }, (_, i) => sugestao(100 - i));
    const f = await abrirSombra(pagina);
    botaoEm(el(f), 'Carregar mais').click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'GET' && x.url === BASE);
    expect(r.request.params.get('antes_de')).toBe(String(100 - PAGINA_SUGESTOES + 1));
    r.flush({ detail: 'Falha temporária' }, { status: 503, statusText: 'x' });
    await bombear(f);
    expect(cartoes(f).length).toBe(PAGINA_SUGESTOES);
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Falha temporária');
    expect(botaoEm(el(f), 'Carregar mais').disabled).toBe(false);
    f.destroy();
  });

  it('página seguinte com itens repetidos não duplica cartões', async () => {
    const pagina = Array.from({ length: PAGINA_SUGESTOES }, (_, i) => sugestao(100 - i));
    const f = await abrirSombra(pagina);
    botaoEm(el(f), 'Carregar mais').click();
    await bombear(f);
    http.expectOne((x) => x.method === 'GET' && x.url === BASE).flush([sugestao(51), sugestao(50), sugestao(49)]);
    await bombear(f);
    const ids = cartoes(f).map((c) => c.getAttribute('aria-labelledby'));
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids.length).toBe(PAGINA_SUGESTOES + 2);
    f.destroy();
  });
});

describe('QA spec 05: config com o endpoint removido do servidor', () => {
  it('número já em sombra, endpoint saiu: mudar só o fuso não manda modo "sombra" (que o servidor recusa)', async () => {
    const f = await abrirConfig(config({ modo: 'sombra', endpoint_configurado: false }));
    const fuso = el(f).querySelector<HTMLSelectElement>('#config-fuso')!;
    fuso.value = 'America/Manaus';
    fuso.dispatchEvent(new Event('change'));
    await bombear(f);
    enviarFormDoTeste(el(f));
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'PUT');
    expect(r.request.body.fuso).toBe('America/Manaus');
    // O servidor responde 422 "endpoint da empresa não configurado" a qualquer PUT com modo sombra.
    // Spec 38: a aba Horário manda só o fuso, então o modo nem vai.
    expect(r.request.body.modo).toBeUndefined();
    r.flush(config({ modo: 'sombra', fuso: 'America/Manaus', endpoint_configurado: false }));
    f.destroy();
  });

  // Spec 38: o fuso é um select; um valor ruim só vem do servidor, e o Salvar da aba não o envia.
  for (const ruim of ['   ', '../etc/passwd', 'America/Sao Paulo']) {
    it(`fuso "${ruim}" (só com espaços ou com caminho) é recusado antes de salvar`, async () => {
      const f = await abrirConfig(config({ fuso: ruim }));
      const form = el(f).querySelector<HTMLSelectElement>('#config-fuso')!.closest('form')!;
      expect(form.querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(false); // Spec 37 (D1)
      form.dispatchEvent(new Event('submit', { cancelable: true }));
      await bombear(f);
      http.expectNone((x) => x.method === 'PUT');
      f.destroy();
    });
  }
});

describe('QA spec 05: horario.ts igual ao servidor', () => {
  it('erroDoDia recusa o que o servidor recusa', () => {
    expect(erroDoDia([['24:00', '24:30']])).not.toBeNull();
    expect(erroDoDia([['8:00', '12:00']])).not.toBeNull();
    expect(erroDoDia([['08:00', '08:00']])).not.toBeNull();
    expect(erroDoDia([['08:00', '18:00'], ['09:00', '10:00']])).not.toBeNull();
    expect(erroDoDia([['08:00', '12:00'], ['08:00', '12:00']])).not.toBeNull();
    expect(erroDoDia([['０８:００', '12:00']])).not.toBeNull();
    expect(erroDoDia([['08:00', '12:00'], ['12:00', '13:00']])).toBeNull();
    expect(erroDoDia([['00:00', '23:59']])).toBeNull();
    expect(erroDoDia([])).toBeNull();
  });

  it('lerHorario + montarHorario: ida e volta estável; lixo vira vazio', () => {
    const h = { seg: [['13:30', '18:00'], ['08:00', '12:00']], dom: [], feriados: ['2026-12-25', '2026-01-01', '2026-12-25'] };
    const montado = montarHorario(lerHorario(JSON.stringify(h)));
    expect(montado).toEqual({ seg: [['08:00', '12:00'], ['13:30', '18:00']], feriados: ['2026-01-01', '2026-12-25'] });
    expect(montarHorario(lerHorario(JSON.stringify(montado)))).toEqual(montado);
    for (const lixo of ['[]', 'null', '"x"', '{"seg": "08:00"}', '{', '', '{"seg": [[1, 2]]}']) {
      expect(montarHorario(lerHorario(lixo)), lixo).toEqual({});
    }
  });
});

// -------------------------------------------------------------------------------------------
// Volta 1: nota contada por code point (como o servidor) e config sem endpoint
describe('QA spec 05 volta 1: nota no limite exato', () => {
  async function digitarNota(f: ComponentFixture<unknown>, valor: string) {
    const campo = el(f).querySelector<HTMLInputElement>('#sugestao-1-nota')!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    await bombear(f);
    return campo;
  }

  const familia = '👩‍👩‍👧'; // 5 code points (3 emojis + 2 ZWJ)
  const casos: [string, string, boolean][] = [
    ['200 famílias ZWJ = 1.000 code points', familia.repeat(200), false],
    ['201 famílias ZWJ = 1.005 code points', familia.repeat(201), true],
    ['1.000 letras com acento combinado (500 x e + U+0301)', 'é'.repeat(500), false],
    ['1.001 code points (1.000 emojis + 1 letra)', '😀'.repeat(1000) + 'a', true],
    ['bandeiras: 500 x 🇧🇷 = 1.000 code points', '🇧🇷'.repeat(500), false],
    ['1.000 emojis com espaços nas pontas', '  ' + '😀'.repeat(1000) + '\n ', false],
  ];
  for (const [nome, valor, grande] of casos) {
    it(nome, async () => {
      const f = await abrirSombra([sugestao(1)]);
      const campo = await digitarNota(f, valor);
      expect(campo.getAttribute('aria-invalid')).toBe(grande ? 'true' : null);
      expect(botaoEm(cartoes(f)[0], 'Boa').disabled).toBe(grande);
      if (!grande) {
        botaoEm(cartoes(f)[0], 'Boa').click();
        await bombear(f);
        const r = http.expectOne((x) => x.method === 'POST');
        expect(r.request.body.nota).toBe(valor.trim());
      } else {
        http.expectNone((x) => x.method === 'POST');
      }
      f.destroy();
    });
  }

  it('1.000 emojis + U+0085 (NEL) no fim: o servidor apara (pydantic strip_whitespace), o painel também deveria', async () => {
    // O pydantic apara U+0085 e aceita a nota (1.000 caracteres); o String.trim() do JS não apara
    const f = await abrirSombra([sugestao(1)]);
    const campo = await digitarNota(f, '😀'.repeat(1000) + '');
    expect(campo.getAttribute('aria-invalid')).toBeNull();
    expect(botaoEm(cartoes(f)[0], 'Boa').disabled).toBe(false);
    f.destroy();
  });

  it('1.000 emojis + U+001C no fim: servidor e painel recusam (nenhum dos dois apara)', async () => {
    const f = await abrirSombra([sugestao(1)]);
    const campo = await digitarNota(f, '😀'.repeat(1000) + '');
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    f.destroy();
  });
});

describe('QA spec 05 volta 1: config em sombra sem endpoint', () => {
  async function enviar(f: ComponentFixture<unknown>) {
    enviarFormDoTeste(el(f));
    await bombear(f);
    return http.expectOne((x) => x.method === 'PUT');
  }

  function digitarCampo(f: ComponentFixture<unknown>, sel: string, valor: string) {
    const i = el(f).querySelector<HTMLInputElement>(sel)!;
    i.value = valor;
    i.dispatchEvent(new Event('input'));
  }

  it('mostra o aviso de sombra sem endpoint', async () => {
    const f = await abrirConfig(config({ modo: 'sombra', endpoint_configurado: false }));
    expect(texto(el(f).querySelector('#config-modo-sem-endpoint'))).toContain('IA pausada');
    f.destroy();
  });

  it('trocar só o agrupamento: sem modo no PUT', async () => {
    const f = await abrirConfig(config({ modo: 'sombra', endpoint_configurado: false }));
    digitarCampo(f, '#config-agrupamento_s', '30');
    await bombear(f);
    const r = await enviar(f);
    expect(r.request.body.modo).toBeUndefined();
    expect(r.request.body.agrupamento_s).toBe(30);
    r.flush(config({ modo: 'sombra', agrupamento_s: 30, endpoint_configurado: false }));
    await bombear(f);
    // Depois de gravar, salvar de novo continua sem o modo
    const r2 = await enviar(f);
    expect(r2.request.body.modo).toBeUndefined();
    r2.flush(config({ modo: 'sombra', agrupamento_s: 30, endpoint_configurado: false }));
    f.destroy();
  });

  it('trocar só o horário: sem modo no PUT', async () => {
    const f = await abrirConfig(config({ modo: 'sombra', endpoint_configurado: false }));
    botaoEm(el(f), 'Adicionar faixa em Segunda').click();
    await bombear(f);
    const r = await enviar(f);
    expect(r.request.body.modo).toBeUndefined();
    expect(r.request.body.horario_json).toEqual({ seg: [['08:00', '18:00']] });
    r.flush(config({ modo: 'sombra', endpoint_configurado: false }));
    f.destroy();
  });

  it('trocar para desligado: modo vai no PUT', async () => {
    const f = await abrirConfig(config({ modo: 'sombra', endpoint_configurado: false }));
    const s = el(f).querySelector<HTMLSelectElement>('#config-modo')!;
    s.value = 'desligado';
    s.dispatchEvent(new Event('change'));
    await bombear(f);
    const r = await enviar(f);
    expect(r.request.body.modo).toBe('desligado');
    r.flush(config({ modo: 'desligado', endpoint_configurado: false }));
    await bombear(f);
    expect(el(f).querySelector('#config-modo-sem-endpoint')).toBeNull();
    // Agora em desligado: o sombra fica indisponível
    expect(el(f).querySelector<HTMLOptionElement>('#config-modo option[value="sombra"]')!.disabled).toBe(true);
    f.destroy();
  });

  it('com o endpoint configurado, o modo sombra continua indo no PUT da aba Quem responde', async () => {
    const f = await abrirConfig(config({ modo: 'sombra', endpoint_configurado: true }));
    // Spec 38: o fuso é da aba Horário e vai sozinho; o modo vai sempre pela aba Quem responde
    const r = await enviar(f); // sem alteração pendente: o Salvar da primeira aba (Quem responde)
    expect(r.request.body.modo).toBe('sombra');
    expect(r.request.body.fuso).toBeUndefined();
    r.flush(config({ modo: 'sombra' }));
    f.destroy();
  });

  it('endpoint sumiu entre a carga e o salvar (422): aviso e o formulário destrava', async () => {
    const f = await abrirConfig(config({ modo: 'desligado', endpoint_configurado: true }));
    const s = el(f).querySelector<HTMLSelectElement>('#config-modo')!;
    s.value = 'sombra';
    s.dispatchEvent(new Event('change'));
    await bombear(f);
    const r = await enviar(f);
    r.flush({ detail: 'endpoint da empresa não configurado' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(botaoEm(el(f), 'Salvar').disabled).toBe(false);
    f.destroy();
  });
});
