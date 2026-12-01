// QA da spec 04 (painel): configuração por número (ConfigNumeroPage) e bloqueios.
// Ataques: numeroId inválido, 404/500 na carga (config ou bloqueios), só o modo "desligado"
// disponível, campos "disponível em breve" desabilitados (inclusive o modo sombra), limite US$
// inválido/vazio, PUT com só modo e limite, 422 tratado ("modo ainda não disponível"), duplo
// envio, troca de número com resposta atrasada, bloqueio com jid malformado, motivo só com
// espaços, unicode no motivo e nos campos, desbloqueio com jid na URL.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { Bloqueio, ConfigAtendimento, Numero } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { ConfigNumeroPage } from '../test/harness-config-numero';
import { NumeroPage } from '../numeros/numero/numero.page';
import { ROTAS_NUMERO, abrirPagina, bombear as pbombear, q as pq, texto as ptexto } from '../test/pagina-numero';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/numeros';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2,
    modo: 'desligado',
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
    ...extra,
  };
}

function bloqueio(jid: string, extra: Partial<Bloqueio> = {}): Bloqueio {
  return { numero_id: 2, jid, motivo: 'colega', criado_em: '2026-10-15T10:00:00', ...extra };
}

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

class ConfirmacaoFalsa {
  readonly perguntas: PerguntaConfirmacao[] = [];
  readonly respostas: Subject<boolean>[] = [];
  perguntar = vi.fn((p: PerguntaConfirmacao) => {
    this.perguntas.push(p);
    const s = new Subject<boolean>();
    this.respostas.push(s);
    return s.asObservable();
  });
  responder(sim: boolean): void {
    const s = this.respostas.at(-1)!;
    s.next(sim);
    s.complete();
  }
}

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;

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

function pedidoConfig(id = 2): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/${id}/config`);
}

function pedidoBloqueios(id = 2): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/${id}/bloqueios`);
}

function responderNumeros(): void {
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja 🏪 Centro'), numero(3, 'Outra')]));
}

async function abrir(
  c: ConfigAtendimento | null = config(),
  b: Bloqueio[] = [],
  id: unknown = 2,
): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', id);
  await bombear(f);
  responderNumeros();
  if (c) {
    pedidoConfig(c.numero_id).flush(c);
    pedidoBloqueios(c.numero_id).flush(b);
    await bombear(f);
  }
  return f;
}

function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = el(f).querySelector<HTMLInputElement>(seletor)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

// Colar um número inteiro num campo vazio (o evento de colagem do navegador): é o que tira o 55 do Brasil
function colar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = el(f).querySelector<HTMLInputElement>(seletor)!;
  i.value = valor;
  i.dispatchEvent(new InputEvent('input', { inputType: 'insertFromPaste' }));
}

function enviar(f: ComponentFixture<unknown>, indice: 0 | 1): void {
  // Spec O, O3: a lista "Não é cliente" também tem formulário; o do bloqueio se acha pelo nome
  const form = indice === 1 ? el(f).querySelector<HTMLFormElement>('form[aria-label="Bloquear contato"]')! : el(f).querySelectorAll<HTMLFormElement>('form')[indice];
  form.dispatchEvent(new Event('submit', { cancelable: true }));
}

// Spec 32 (CA32.5): bloquear pela configuração pergunta antes; aqui se envia e se confirma.
async function enviarBloqueioConfirmando(f: ComponentFixture<unknown>): Promise<void> {
  enviar(f, 1);
  await bombear(f);
  confirmacao.responder(true);
  await bombear(f);
}

function botao(f: ComponentFixture<unknown>, rotulo: string, dentro: ParentNode = el(f)): HTMLButtonElement {
  const b = Array.from(dentro.querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

// Spec 20: o "Desbloquear" da tabela é só-ícone, com o jid no aria-label.
function botaoDesbloquear(f: ComponentFixture<unknown>): HTMLButtonElement {
  const b = el(f).querySelector<HTMLButtonElement>('button[aria-label^="Desbloquear "]');
  if (!b) throw new Error('botão "Desbloquear" não encontrado');
  return b;
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter(ROTAS_NUMERO, withComponentInputBinding()),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 config: carga', () => {
  for (const id of ['abc', '-2', '2.5', '', '0x2', '99999999999999999999']) {
    // Spec 38: o :numeroId inválido é tratado pela página do número (as abas nem são montadas)
    it(`numeroId inválido (${JSON.stringify(id)}): erro e nenhuma chamada ao atendimento`, async () => {
      const f = TestBed.createComponent(NumeroPage);
      f.componentRef.setInput('numeroId', id);
      await bombear(f);
      const alerta = el(f).querySelector('[role="alert"]')!;
      expect(texto(alerta)).toContain('Número inválido');
      // Spec 20 (CA20.24): sem "Tentar de novo", com o link "Voltar à lista" (Spec 38: para /numeros)
      expect(Array.from(el(f).querySelectorAll('button')).map(texto)).not.toContain('Tentar de novo');
      const voltar = Array.from(alerta.querySelectorAll('a')).find((a) => texto(a) === 'Voltar à lista');
      expect(voltar?.getAttribute('href')).toBe('/numeros');
      http.expectNone((r) => r.url.startsWith('/api/atendimento'));
      f.destroy();
    });
  }

  it('título com o apelido do número (emoji) e voltar para a lista de Números', async () => {
    const h = await abrirPagina(http, '/numeros/2/quem-responde', {
      configs: { 2: config() },
      numeros: [numero(2, 'Loja 🏪 Centro'), numero(3, 'Outra')],
    });
    expect(ptexto(pq(h, 'h1'))).toContain('Loja 🏪 Centro');
    const voltar = Array.from((h.routeNativeElement as HTMLElement).querySelectorAll('a')).find((a) => ptexto(a) === 'Todos os números');
    expect(voltar?.getAttribute('href')).toBe('/numeros');
  });

  it('404 na config: erro com o detail e "Tentar de novo" pede a config de novo', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/2/quem-responde');
    await pbombear(h);
    responderNumeros();
    pedidoConfig().flush({ detail: 'Número não encontrado' }, { status: 404, statusText: 'x' });
    http.match((r) => r.url.endsWith('/resumo')).forEach((r) => r.flush([]));
    await pbombear(h);
    expect(ptexto(pq(h, '[role="alert"]'))).toContain('Número não encontrado');
    expect(pq(h, 'form')).toBeNull();
    Array.from((h.routeNativeElement as HTMLElement).querySelectorAll('button')).find((b) => ptexto(b) === 'Tentar de novo')!.click();
    await pbombear(h);
    pedidoConfig().flush(config());
    http.match((r) => r.url.endsWith('/resumo')).forEach((r) => r.flush([]));
    http.match((r) => r.url.endsWith('/grupos')).forEach((r) => r.flush([]));
    http.match((r) => r.url.endsWith('/bloqueios') || r.url.includes('/conversas')).forEach((r) => r.flush([]));
    await pbombear(h);
    expect(pq(h, '[role="alert"]')).toBeNull();
    expect(pq(h, 'form')).not.toBeNull();
  });

  it('500 só nos bloqueios: erro na aba Contatos, sem derrubar a página', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/2/contatos');
    await pbombear(h);
    responderNumeros();
    pedidoConfig().flush(config());
    pedidoBloqueios().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    http.match((r) => r.url.endsWith('/resumo')).forEach((r) => r.flush([]));
    http.match((r) => r.url.includes('/conversas')).forEach((r) => r.flush([]));
    await pbombear(h);
    expect(ptexto(pq(h, 'section[aria-labelledby="titulo-bloqueios"] [role="alert"]'))).toBe('x');
    expect(ptexto(pq(h, 'main, body'))).not.toContain('Carregando a configuração');
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 config: modo e campos em breve', () => {
  // Spec 05: o sombra existe, mas só com o endpoint da empresa configurado (aqui não está).
  // Spec 06: os modos com IA também existem, e também pedem o endpoint.
  it('só "desligado" está habilitado; o sombra e os outros 3 pedem o endpoint', async () => {
    const f = await abrir();
    const opcoes = Array.from(el(f).querySelectorAll<HTMLOptionElement>('#config-modo option'));
    expect(opcoes.map((o) => o.value)).toEqual(['desligado', 'sombra', 'ia_primeiro', 'humano_primeiro', 'so_fora_do_horario']);
    expect(opcoes[0].disabled).toBe(false);
    expect(texto(opcoes[0])).not.toContain('disponível em breve');
    for (const o of opcoes.slice(1)) expect(o.disabled).toBe(true);
    for (const o of opcoes.slice(2)) expect(texto(o)).toContain('(endpoint da empresa não configurado)');
    expect(texto(opcoes[1])).toContain('Sombra');
    expect(texto(opcoes[1])).toContain('endpoint da empresa não configurado');
    expect(el(f).querySelector<HTMLSelectElement>('#config-modo')!.value).toBe('desligado');
    f.destroy();
  });

  it('campos das specs 05 a 07: todos editáveis, com o valor atual (null vira vazio, unicode preservado)', async () => {
    const f = await abrir(config({ mensagem_transferencia: 'Já te passo 🙏 para o time', grupo_interno_jid: null, fuso: 'America/Sao_Paulo' }));
    // Spec 05: agrupamento e fuso passaram a valer. Spec 06: carência, retorno, limite por hora e
    // mensagem de transferência. Spec 07: turnos, alerta e grupo interno (não há mais "em breve").
    const ids = ['max_turnos_ia', 'alerta_sem_resposta_min', 'grupo_interno_jid'];
    for (const id of ids) {
      const i = el(f).querySelector<HTMLInputElement>(`#config-${id}`);
      expect(i, id).not.toBeNull();
      expect(i!.disabled, id).toBe(false);
      // Rótulo associado (acessível).
      expect(el(f).querySelector(`label[for="config-${id}"]`), id).not.toBeNull();
    }
    expect(el(f).querySelector<HTMLInputElement>('#config-agrupamento_s')!.value).toBe('8');
    expect(el(f).querySelector<HTMLSelectElement>('#config-grupo_interno_jid')!.value).toBe('');
    expect(el(f).querySelector<HTMLTextAreaElement>('#config-mensagem_transferencia')!.value).toBe('Já te passo 🙏 para o time');
    expect(el(f).querySelector<HTMLTextAreaElement>('#config-mensagem_transferencia')!.disabled).toBe(false);
    expect(texto(el(f))).not.toContain('Disponível em breve');
    // Revisão final: o limite diário em US$ não aparece no atendimento (não há custo por token).
    expect(el(f).querySelector('#config-limite')).toBeNull();
    f.destroy();
  });

  // Revisão final: o limite diário por conversa (US$) não tem efeito no atendimento (o endpoint da
  // empresa não tem custo por token): saiu da tela e do PUT. Os testes do campo viraram estes.
  it('limite diário: não aparece, qualquer que seja o valor gravado', async () => {
    for (const limite of [0.5, null, 1]) {
      const f = await abrir(config({ limite_diario_usd: limite }));
      expect(el(f).querySelector('#config-limite')).toBeNull();
      expect(texto(el(f))).not.toContain('Limite diário');
      f.destroy();
    }
  });

  it('salvar: PUT só com o modo (sem o limite diário), aviso e aplica a resposta', async () => {
    const f = await abrir(config({ limite_diario_usd: 0.75 }));
    enviar(f, 0);
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'PUT' && x.url === `${BASE}/2/config`);
    expect(r.request.body).toEqual({ modo: 'desligado' });
    expect(botao(f, 'Salvando…').disabled).toBe(true); // Spec 37 (D1): o texto muda durante o envio
    r.flush(config({ limite_diario_usd: 0.75 }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Configuração salva.');
    expect(botao(f, 'Salvar').disabled).toBe(false);
    f.destroy();
  });

  it('422 "modo ainda não disponível": aviso com o detail e o formulário continua', async () => {
    const f = await abrir();
    enviar(f, 0);
    await bombear(f);
    http
      .expectOne((x) => x.method === 'PUT')
      .flush({ detail: 'modo ainda não disponível' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|modo ainda não disponível');
    expect(el(f).querySelector('form')).not.toBeNull();
    expect(botao(f, 'Salvar').disabled).toBe(false);
    f.destroy();
  });

  it('422 com lista de validação (campo extra) vira texto legível', async () => {
    const f = await abrir();
    enviar(f, 0);
    await bombear(f);
    http.expectOne((x) => x.method === 'PUT').flush(
      { detail: [{ loc: ['body', 'limite_diario_usd'], msg: 'Input should be greater than or equal to 0' }] },
      { status: 422, statusText: 'x' },
    );
    await bombear(f);
    expect(avisos()).toContain('erro|limite_diario_usd: Input should be greater than or equal to 0');
    f.destroy();
  });

  it('config vinda do servidor com modo "sombra": salvar dá 422 e o painel trata sem quebrar', async () => {
    const f = await abrir(config({ modo: 'sombra' }));
    enviar(f, 0);
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'PUT');
    r.flush({ detail: 'modo ainda não disponível' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|modo ainda não disponível');
    f.destroy();
  });

  it('duplo envio: um PUT só', async () => {
    const f = await abrir();
    enviar(f, 0);
    enviar(f, 0);
    await bombear(f);
    expect(http.match((x) => x.method === 'PUT').length).toBe(1);
    f.destroy();
  });

  it('resposta do PUT do número 2 que chega depois de abrir o número 3 não sobrescreve o 3', async () => {
    const f = await abrir(config({ numero_id: 2 }));
    digitar(f, '#config-agrupamento_s', '20');
    await bombear(f);
    enviar(f, 0);
    await bombear(f);
    const put = http.expectOne((x) => x.method === 'PUT' && x.url === `${BASE}/2/config`);
    f.componentRef.setInput('numeroId', 3);
    await bombear(f);
    pedidoConfig(3).flush(config({ numero_id: 3, agrupamento_s: 30, mensagem_transferencia: 'do 3' }));
    pedidoBloqueios(3).flush([]);
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#config-agrupamento_s')!.value).toBe('30');
    put.flush(config({ numero_id: 2, agrupamento_s: 20, mensagem_transferencia: 'do 2' }));
    await bombear(f);
    // A tela é do número 3: os campos têm que continuar os do 3 (antes o teste usava o limite diário).
    expect(el(f).querySelector<HTMLInputElement>('#config-agrupamento_s')!.value).toBe('30');
    expect(el(f).querySelector<HTMLInputElement>('#config-mensagem_transferencia')!.value).toBe('do 3');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 config: bloqueios', () => {
  it('lista vazia: "Nenhum contato bloqueado" e sem tabela', async () => {
    const f = await abrir();
    expect(texto(el(f))).toContain('Nenhum contato bloqueado');
    expect(el(f).querySelector('table')).toBeNull();
    f.destroy();
  });

  it('tabela: jid, motivo (unicode), "Sem motivo" para null, data', async () => {
    const f = await abrir(config(), [
      bloqueio('5542999990001@s.whatsapp.net', { motivo: 'colega 👷 do estoque — مرحبا' }),
      bloqueio('5542999990002@s.whatsapp.net', { motivo: null }),
    ]);
    const linhas = Array.from(el(f).querySelectorAll('tbody tr')).map(texto);
    expect(linhas[0]).toContain('42 99999-0001');
    expect(linhas[0]).toContain('colega 👷 do estoque — مرحبا');
    expect(linhas[0]).toContain('15/10/2026');
    expect(linhas[1]).toContain('Sem motivo');
    f.destroy();
  });

  // U5, lote 7 (U20c): o campo tem a máscara do telefone; só o jid colado com "@" é conferido na hora (o número incompleto, ao sair do campo)
  for (const ruim of ['5542999990000@g.us', '5542999990000@lid', 'status@broadcast', '5542999990000@s.whatsapp.net.evil']) {
    it(`jid malformado "${ruim}": aria-invalid, mensagem e Bloquear desabilitado`, async () => {
      const f = await abrir();
      digitar(f, '#bloqueio-jid', ruim);
      await bombear(f);
      expect(el(f).querySelector('#bloqueio-jid')!.getAttribute('aria-invalid')).toBe('true');
      expect(el(f).querySelector('#bloqueio-jid-erro')).not.toBeNull();
      const formDoBloqueio = el(f).querySelector('form[aria-label="Bloquear contato"]')!;
      expect(botao(f, 'Bloquear', formDoBloqueio).disabled).toBe(true);
      enviar(f, 1);
      await bombear(f);
      http.expectNone((r) => r.method === 'POST');
      f.destroy();
    });
  }

  it('U20c: número incompleto fica inválido ao sair do campo e letras somem', async () => {
    const f = await abrir();
    digitar(f, '#bloqueio-jid', '1234567');
    await bombear(f);
    expect(el(f).querySelector('#bloqueio-jid')!.getAttribute('aria-invalid')).toBeNull();
    el(f).querySelector('#bloqueio-jid')!.dispatchEvent(new Event('blur'));
    await bombear(f);
    expect(el(f).querySelector('#bloqueio-jid')!.getAttribute('aria-invalid')).toBe('true');
    expect(texto(el(f).querySelector('#bloqueio-jid-erro'))).toContain('DDD');
    digitar(f, '#bloqueio-jid', 'abc');
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe('');
    f.destroy();
  });

  it('U20c: digitado, a máscara segue o que foi digitado no limite de 11 dígitos (uma tecla a mais em "(55) 99999-8888" não muda o número) e o jid leva o 55', async () => {
    const f = await abrir();
    digitar(f, '#bloqueio-jid', '(55) 99999-88889');
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe('(55) 99999-8888');
    expect(el(f).querySelector('#bloqueio-jid')!.getAttribute('aria-invalid')).toBeNull();
    await enviarBloqueioConfirmando(f);
    expect(http.expectOne((x) => x.method === 'POST').request.body).toEqual({ jid: '5555999998888', motivo: null });
    f.destroy();
  });

  for (const [colado, mascarado, jid] of [
    ['5542999990000', '(42) 99999-0000', '5542999990000'],
    ['55 42 99999 0000', '(42) 99999-0000', '5542999990000'],
    ['554299990000', '(42) 9999-0000', '554299990000'],
    ['+5542999990000', '+5542999990000', '5542999990000'],
  ]) {
    it(`U20c: "${colado}" colado vira "${mascarado}" e envia o jid ${jid} (o 55 só cai no número inteiro; o "+" leva só os dígitos)`, async () => {
      const f = await abrir();
      colar(f, '#bloqueio-jid', colado);
      await bombear(f);
      expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value, colado).toBe(mascarado);
      expect(el(f).querySelector('#bloqueio-jid')!.getAttribute('aria-invalid'), colado).toBeNull();
      await enviarBloqueioConfirmando(f);
      expect(http.expectOne((x) => x.method === 'POST').request.body, colado).toEqual({ jid, motivo: null });
      f.destroy();
    });
  }

  for (const estrangeiro of ['351912345678', '00351912345678']) {
    it(`U20c: "${estrangeiro}" colado (mais de 11 dígitos, sem + e sem 55) mostra erro e não envia nem corta o número`, async () => {
      const f = await abrir();
      colar(f, '#bloqueio-jid', estrangeiro);
      await bombear(f);
      expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe(estrangeiro);
      expect(el(f).querySelector('#bloqueio-jid')!.getAttribute('aria-invalid')).toBe('true');
      expect(texto(el(f).querySelector('#bloqueio-jid-erro'))).toContain('mais de 11 dígitos');
      const formDoBloqueio = el(f).querySelector('form[aria-label="Bloquear contato"]')!;
      expect(botao(f, 'Bloquear', formDoBloqueio).disabled).toBe(true);
      enviar(f, 1);
      await bombear(f);
      http.expectNone((r) => r.method === 'POST');
      f.destroy();
    });
  }

  it('U20c: colar num campo já preenchido não tira o 55 (a máscara segue o limite de 11 dígitos)', async () => {
    const f = await abrir();
    digitar(f, '#bloqueio-jid', '4');
    colar(f, '#bloqueio-jid', '45542999990000');
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe('(45) 54299-9990');
    f.destroy();
  });

  it('jid vazio ou só espaços: Bloquear desabilitado, sem erro de formato', async () => {
    const f = await abrir();
    digitar(f, '#bloqueio-jid', '    ');
    await bombear(f);
    const formDoBloqueio = el(f).querySelector('form[aria-label="Bloquear contato"]')!;
    expect(botao(f, 'Bloquear', formDoBloqueio).disabled).toBe(true);
    expect(el(f).querySelector('#bloqueio-jid-erro')).toBeNull();
    enviar(f, 1);
    await bombear(f);
    http.expectNone((r) => r.method === 'POST');
    f.destroy();
  });

  it('bloquear: POST com jid aparado e motivo só de espaços como null; limpa os campos e recarrega', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '  5542999990000  ');
    digitar(f, '#bloqueio-motivo', '   ');
    await bombear(f);
    await enviarBloqueioConfirmando(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/2/bloqueios`);
    expect(r.request.body).toEqual({ jid: '5542999990000', motivo: null });
    r.flush(bloqueio('5542999990000@s.whatsapp.net', { motivo: null }), { status: 201, statusText: 'Created' });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Contato bloqueado.');
    pedidoBloqueios().flush([bloqueio('5542999990000@s.whatsapp.net', { motivo: null })]);
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe('');
    expect(el(f).querySelectorAll('tbody tr').length).toBe(1);
    f.destroy();
  });

  it('bloquear com jid completo e motivo com emoji', async () => {
    const f = await abrir();
    digitar(f, '#bloqueio-jid', '5542999990000@s.whatsapp.net');
    digitar(f, '#bloqueio-motivo', ' fornecedor 🚚 ');
    await bombear(f);
    await enviarBloqueioConfirmando(f);
    const r = http.expectOne((x) => x.method === 'POST');
    expect(r.request.body).toEqual({ jid: '5542999990000@s.whatsapp.net', motivo: 'fornecedor 🚚' });
    r.flush(bloqueio('5542999990000@s.whatsapp.net'));
    f.destroy();
  });

  it('erro 409/422 ao bloquear: aviso com o detail e os campos ficam', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '5542999990000');
    await bombear(f);
    await enviarBloqueioConfirmando(f);
    http.expectOne((x) => x.method === 'POST').flush({ detail: 'Contato já bloqueado' }, { status: 409, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Contato já bloqueado');
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe('(42) 99999-0000'); // U5, lote 7 (U20c): o campo tem a máscara do telefone
    f.destroy();
  });

  it('duplo envio do bloqueio: um POST só', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '5542999990000');
    await bombear(f);
    enviar(f, 1);
    enviar(f, 1);
    await bombear(f);
    confirmacao.respostas.forEach((r) => {
      r.next(true);
      r.complete();
    });
    await bombear(f);
    expect(http.match((x) => x.method === 'POST').length).toBe(1);
    f.destroy();
  });

  it('desbloquear: DELETE com o jid codificado e recarrega a lista', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    confirmacao.responder(true);
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'DELETE');
    expect(r.request.url).toBe(`${BASE}/2/bloqueios/5542999990001%40s.whatsapp.net`);
    r.flush({});
    await bombear(f);
    expect(avisos()).toContain('sucesso|Contato desbloqueado: a conversa fica com o colaborador.');
    pedidoBloqueios().flush([]);
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhum contato bloqueado');
    f.destroy();
  });

  it('erro ao desbloquear: aviso, lista igual', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectOne((x) => x.method === 'DELETE').flush({ detail: 'Bloqueio não encontrado' }, { status: 404, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Bloqueio não encontrado');
    expect(el(f).querySelectorAll('tbody tr').length).toBe(1);
    f.destroy();
  });

  it('falha ao recarregar a lista depois de bloquear: recarrega a tela, sem travar', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '5542999990000');
    await bombear(f);
    await enviarBloqueioConfirmando(f);
    http.expectOne((x) => x.method === 'POST').flush(bloqueio('5542999990000@s.whatsapp.net'));
    await bombear(f);
    pedidoBloqueios().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    // Spec 38: a falha da recarga vira o erro da seção de bloqueios (a tela não trava nem recarrega a config)
    expect(texto(el(f).querySelector('section[aria-labelledby="titulo-bloqueios"] [role="alert"]'))).toBe('x');
    http.expectNone((r) => r.url === `${BASE}/2/config`);
    // O formulário de bloquear segue livre
    expect(el(f).querySelector<HTMLButtonElement>('form[aria-label="Bloquear contato"] button[type=submit]')!.disabled).toBe(true); // campo vazio de novo
    colar(f, '#bloqueio-jid', '5542999990000');
    await bombear(f);
    expect(el(f).querySelector<HTMLButtonElement>('form[aria-label="Bloquear contato"] button[type=submit]')!.disabled).toBe(false);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 config: confirmação do desbloqueio e respostas atrasadas', () => {
  async function trocarPara3(f: ComponentFixture<unknown>, b: Bloqueio[] = []): Promise<void> {
    f.componentRef.setInput('numeroId', 3);
    await bombear(f);
    pedidoConfig(3).flush(config({ numero_id: 3 }));
    pedidoBloqueios(3).flush(b);
    await bombear(f);
  }

  it('desbloquear pergunta antes, com o jid; cancelar não chama a API e o botão fica livre', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Desbloquear contato');
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-0001');
    confirmacao.responder(false);
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    expect(botaoDesbloquear(f).disabled).toBe(false);
    expect(el(f).querySelectorAll('tbody tr').length).toBe(1);
    expect(avisos()).toEqual([]);
    f.destroy();
  });

  it('confirmação do número 2 respondida depois de abrir o número 3 é descartada (nenhum DELETE)', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    await trocarPara3(f, [bloqueio('5542999990003@s.whatsapp.net', { numero_id: 3 })]);
    confirmacao.responder(true);
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    expect(botaoDesbloquear(f).disabled).toBe(false);
    f.destroy();
  });

  it('confirmação respondida depois de ir ao 3 e voltar ao 2 também é descartada', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    await trocarPara3(f);
    f.componentRef.setInput('numeroId', 2);
    await bombear(f);
    pedidoConfig(2).flush(config());
    pedidoBloqueios(2).flush([bloqueio('5542999990001@s.whatsapp.net')]);
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectNone((x) => x.method === 'DELETE');
    f.destroy();
  });

  it('confirmação respondida depois de destruir a tela é descartada', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    f.destroy();
    confirmacao.responder(true);
    await new Promise((r) => setTimeout(r, 0));
    http.expectNone((x) => x.method === 'DELETE');
  });

  it('DELETE do 2 que volta com sucesso depois de abrir o 3: aviso com o apelido do 2, sem mexer no 3', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const del = http.expectOne(
      (x) => x.method === 'DELETE' && x.url === `${BASE}/2/bloqueios/5542999990001%40s.whatsapp.net`,
    );
    await trocarPara3(f, [bloqueio('5542999990003@s.whatsapp.net', { numero_id: 3 })]);
    // O DELETE do 2 em voo não trava a tela do 3.
    expect(botaoDesbloquear(f).disabled).toBe(false);
    del.flush({});
    await bombear(f);
    expect(avisos()).toContain('sucesso|Loja 🏪 Centro: Contato desbloqueado: a conversa fica com o colaborador.');
    http.expectNone((x) => x.method === 'GET' && x.url === `${BASE}/2/bloqueios`);
    expect(Array.from(el(f).querySelectorAll('tbody tr')).map(texto).join()).toContain('42 99999-0003');
    f.destroy();
  });

  it('DELETE do 2 que falha depois de abrir o 3: erro com o apelido do 2 na frente do detail', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const del = http.expectOne((x) => x.method === 'DELETE');
    await trocarPara3(f);
    del.flush({ detail: 'Bloqueio não encontrado' }, { status: 404, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Loja 🏪 Centro: Bloqueio não encontrado');
    f.destroy();
  });

  it('DELETE que volta depois de destruir a tela: aviso com prefixo e nenhum GET novo', async () => {
    const f = await abrir(config(), [bloqueio('5542999990001@s.whatsapp.net')]);
    botaoDesbloquear(f).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const del = http.expectOne((x) => x.method === 'DELETE');
    f.destroy();
    del.flush({});
    await new Promise((r) => setTimeout(r, 0));
    expect(avisos()).toContain('sucesso|Loja 🏪 Centro: Contato desbloqueado: a conversa fica com o colaborador.');
    http.expectNone((x) => x.method === 'GET' && x.url.includes('/bloqueios'));
  });

  it('número fora da lista: o prefixo cai para "Número N"', async () => {
    const f = TestBed.createComponent(ConfigNumeroPage);
    f.componentRef.setInput('numeroId', 7);
    await bombear(f);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
    pedidoConfig(7).flush(config({ numero_id: 7 }));
    pedidoBloqueios(7).flush([bloqueio('5542999990007@s.whatsapp.net', { numero_id: 7 })]);
    await bombear(f);
    botaoDesbloquear(f).click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const del = http.expectOne((x) => x.method === 'DELETE' && x.url.startsWith(`${BASE}/7/`));
    f.componentRef.setInput('numeroId', 3);
    await bombear(f);
    del.flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Número 7: Não foi possível desbloquear o contato. (HTTP 500)');
    f.destroy();
  });

  it('salvar do 2 que falha depois de abrir o 3: erro com o apelido do 2 e Salvar livre', async () => {
    const f = await abrir();
    enviar(f, 0);
    await bombear(f);
    const put = http.expectOne((x) => x.method === 'PUT');
    await trocarPara3(f);
    put.flush({ detail: 'modo ainda não disponível' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Loja 🏪 Centro: modo ainda não disponível');
    expect(botao(f, 'Salvar').disabled).toBe(false);
    f.destroy();
  });

  it('bloquear do 2 que volta depois de abrir o 3: aviso com o apelido e o campo do 3 intacto', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '5542999990000');
    await bombear(f);
    await enviarBloqueioConfirmando(f);
    const post = http.expectOne((x) => x.method === 'POST');
    await trocarPara3(f);
    colar(f, '#bloqueio-jid', '5542999990333');
    await bombear(f);
    post.flush(bloqueio('5542999990000@s.whatsapp.net'));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Loja 🏪 Centro: Contato bloqueado.');
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe('(42) 99999-0333'); // U5, lote 7 (U20c): o campo tem a máscara do telefone
    http.expectNone((x) => x.method === 'GET' && x.url === `${BASE}/2/bloqueios`);
    f.destroy();
  });
});
