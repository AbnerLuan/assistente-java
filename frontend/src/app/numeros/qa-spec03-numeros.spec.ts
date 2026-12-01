// QA da spec 03 (painel): tela "Números", NumerosService e o formulário "Conectar novo".
// Ataques: lista vazia, erro na carga (e no polling, que não pode trocar a lista por erro),
// polling de 15 s que para ao sair da tela, resposta atrasada descartada, 502 evolution_* com a
// mensagem traduzida, 409/422 no formulário, campos vazios/só espaços, dois cliques, confirmação
// de Desconectar/Excluir (cancelar não chama a API), Excluir desabilitado no principal e com
// conversas, apelido com emoji, nada de token/hash/URL do webhook na tela nem no console.
// API sempre simulada (HttpTestingController); só o setInterval é falso (o CDK usa setTimeout).
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { Numero, NumeroCriado, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { JanelaModal, JanelaRef } from '../atendimento/dialogo/janela-modal';
import { NovoNumeroDialog } from './novo-numero.dialog';
import { INTERVALO_LISTA_MS, NumerosPage, motivoSemExclusao } from './numeros.page';
import { NumerosService, ROTULO_STATUS, mensagemNumeros } from './numeros.service';
import { QrDialog } from './qr.dialog';
import { HttpErrorResponse } from '@angular/common/http';

@Component({ template: '' })
class Vazio {}

function numero(id: number, extra: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido: `Número ${id}`,
    telefone: null,
    status: 'conectado',
    status_em: '2026-10-16T09:30:00',
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}

const PRINCIPAL = numero(1, {
  instancia: 'principal',
  apelido: 'Pessoal',
  principal: true,
  telefone: '5542999990001',
  conversas: 12,
});
const VENDAS = numero(4, {
  instancia: 'atend-joao',
  apelido: 'João - Vendas',
  status: 'desconectado',
  conversas: 3,
});
const LIVRE = numero(7, { instancia: 'atend-livre', apelido: 'Livre', status: 'conectando', status_em: null });

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar = vi.fn();
}

// Spec 21: a JanelaModal no lugar do HlmDialogService; abrir() devolve o Observable do resultado.
class DialogosFalsos {
  readonly abertos: { componente: unknown; opcoes: Record<string, unknown>; fechar: Subject<unknown> }[] = [];
  abrir = vi.fn((componente: unknown, opcoes: Record<string, unknown> = {}) => {
    const fechar = new Subject<unknown>();
    this.abertos.push({ componente, opcoes, fechar });
    return fechar.asObservable();
  });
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
let statusFalso: StatusFalso;
let dialogos: DialogosFalsos;
let confirmacao: ConfirmacaoFalsa;
let ref: { fechar: ReturnType<typeof vi.fn> };

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  statusFalso = new StatusFalso();
  dialogos = new DialogosFalsos();
  confirmacao = new ConfirmacaoFalsa();
  ref = { fechar: vi.fn() };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: statusFalso },
      { provide: JanelaModal, useValue: dialogos },
      { provide: Confirmacao, useValue: confirmacao },
      { provide: JanelaRef, useValue: ref },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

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

function pedidosLista(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === '/api/numeros');
}

function pedidoLista(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros');
}

function nenhumPedido(): void {
  http.expectNone(() => true);
}

async function abrirPagina(lista: Numero[] | null = [PRINCIPAL, VENDAS, LIVRE]): Promise<ComponentFixture<NumerosPage>> {
  const f = TestBed.createComponent(NumerosPage);
  f.detectChanges();
  if (lista) {
    pedidoLista().flush(lista);
    await bombear(f);
  }
  return f;
}

function linha(f: ComponentFixture<unknown>, id: number): HTMLElement {
  const l = el(f).querySelector<HTMLElement>(`tr[data-numero="${id}"]`);
  if (!l) throw new Error(`linha ${id} não está na tabela`);
  return l;
}

// Spec 21: sem menu suspenso; cada ação da linha é um botão só-ícone sempre visível, com
// aria-label "<Ação> <apelido>" (o Excluir desabilitado leva o motivo depois de ": ").
function acoesDe(f: ComponentFixture<unknown>, apelido: string): HTMLButtonElement[] {
  const botoes = Array.from(el(f).querySelectorAll<HTMLButtonElement>('tbody button[aria-label]')).filter((b) => {
    const rotulo = b.getAttribute('aria-label') ?? '';
    return !b.closest('app-ajuda') && (rotulo.endsWith(` ${apelido}`) || rotulo.includes(` ${apelido}: `));
  });
  if (!botoes.length) throw new Error(`ações de ${apelido} não encontradas`);
  return botoes;
}

function item(itens: HTMLButtonElement[], rotulo: string): HTMLButtonElement {
  const i = itens.find((x) => (x.getAttribute('aria-label') ?? '').startsWith(`${rotulo} `));
  if (!i) throw new Error(`ação ${rotulo} não está na linha (${itens.map((x) => x.getAttribute('aria-label')).join(' | ')})`);
  return i;
}

function aguarde(f: ComponentFixture<unknown>, apelido: string): HTMLButtonElement | null {
  return el(f).querySelector<HTMLButtonElement>(`button[aria-label="Aguarde: ação em andamento em ${apelido}"]`);
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  configurar();
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Números: lista', () => {
  it('lista vazia: mensagem e botão de conectar, sem tabela', async () => {
    const f = await abrirPagina([]);
    expect(el(f).querySelector('table')).toBeNull();
    expect(texto(el(f))).toContain('Nenhum número cadastrado');
    const botoes = Array.from(el(f).querySelectorAll('button')).filter((b) => texto(b) === 'Conectar novo');
    expect(botoes.length).toBe(2);
    f.destroy();
  });

  it('carregando: mostra "Carregando os números" até a resposta', async () => {
    const f = await abrirPagina(null);
    expect(texto(el(f))).toContain('Carregando os números');
    pedidoLista().flush([]);
    await bombear(f);
    expect(texto(el(f))).not.toContain('Carregando os números');
    f.destroy();
  });

  it('tabela: apelido, principal, telefone/"Não pareado", status com selo, desde, conversas', async () => {
    const f = await abrirPagina();
    expect(el(f).querySelectorAll('tbody tr').length).toBe(3);
    const p = linha(f, 1);
    expect(texto(p)).toContain('Pessoal');
    expect(texto(p.querySelector('.otz-tag--neutra'))).toBe('Principal');
    expect(texto(p)).toContain('(42) 99999-0001');
    expect(p.querySelector('[data-status]')?.getAttribute('data-status')).toBe('conectado');
    expect(texto(p.querySelector('[data-status]'))).toBe('Conectado');
    expect(p.querySelector('[data-status] .otz-tag--concluido i.pi[aria-hidden="true"]')).not.toBeNull();
    expect(texto(p)).toContain('16/10/2026 09:30');
    expect(texto(p)).toContain('12');

    const v = linha(f, 4);
    expect(texto(v)).toContain('Não pareado');
    expect(texto(v.querySelector('[data-status]'))).toBe('Desconectado');
    expect(v.querySelector('[data-status] .otz-tag--erro i.pi[aria-hidden="true"]')).not.toBeNull();
    expect(v.querySelector('[data-status] .otz-tag--concluido')).toBeNull();
    expect(texto(v)).not.toContain('Principal');

    const l = linha(f, 7);
    expect(texto(l.querySelector('[data-status]'))).toBe('Conectando');
    expect(texto(l)).toContain('Sem registro');
    f.destroy();
  });

  it('status fora do contrato (ex.: "qrcode") mostra o texto cru na tag padrão, sem quebrar', async () => {
    const f = await abrirPagina([numero(9, { status: 'qrcode' as Numero['status'] })]);
    const s = linha(f, 9).querySelector('[data-status]')!;
    expect(texto(s)).toBe('qrcode');
    const tag = s.querySelector('.otz-tag')!;
    expect(tag).not.toBeNull();
    expect(tag.className.trim()).toBe('otz-tag');
    expect(tag.querySelector('i.pi[aria-hidden="true"]')).not.toBeNull();
    f.destroy();
  });

  it('número inativo aparece marcado', async () => {
    const f = await abrirPagina([numero(2, { ativo: false })]);
    expect(texto(linha(f, 2))).toContain('Inativo');
    f.destroy();
  });

  it('apelido com emoji, acentos e RTL é preservado', async () => {
    const apelido = 'Atendimento 🚀🇧🇷 Ação — مرحبا';
    const f = await abrirPagina([numero(3, { apelido })]);
    expect(texto(linha(f, 3))).toContain(apelido);
    const rotulos = Array.from(el(f).querySelectorAll('button[aria-label]')).map((b) => b.getAttribute('aria-label'));
    // Spec 38 (D9): as ações variam com a conexão; Desativar existe sempre
    expect(rotulos).toContain(`Desativar ${apelido}`);
    f.destroy();
  });

  it('erro na carga inicial: mensagem na tela e "Tentar de novo" refaz a consulta', async () => {
    const f = await abrirPagina(null);
    pedidoLista().flush({ detail: 'Falhou feio' }, { status: 500, statusText: 'ISE' });
    await bombear(f);
    const alerta = el(f).querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('Falhou feio');
    const tentar = Array.from(el(f).querySelectorAll('button')).find((b) => texto(b) === 'Tentar de novo')!;
    tentar.click();
    await bombear(f);
    pedidoLista().flush([PRINCIPAL]);
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(el(f).querySelector('tr[data-numero="1"]')).not.toBeNull();
    f.destroy();
  });

  it('erro sem detail: mensagem padrão com o HTTP', async () => {
    const f = await abrirPagina(null);
    pedidoLista().flush('x', { status: 503, statusText: 'x' });
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Não foi possível carregar os números.');
    f.destroy();
  });

  it('nenhum token, hash ou URL do webhook é exibido, mesmo que a API mande campos a mais', async () => {
    const espioes = (['log', 'info', 'warn', 'error', 'debug'] as const).map((m) =>
      vi.spyOn(console, m).mockImplementation(() => undefined),
    );
    const vazado = {
      ...VENDAS,
      token: 'TOKENsecretoHMAC',
      webhook_url: 'http://bot:8000/webhook/evolution/atend-joao/TOKENsecretoHMAC',
      segredo_hash: 'HASHsha256abc',
      qr: { base64: 'data:image/png;base64,QRvazadoNaLista' },
    } as unknown as Numero;
    const f = await abrirPagina([vazado]);
    const html = el(f).innerHTML;
    expect(html).not.toContain('TOKENsecretoHMAC');
    expect(html).not.toContain('HASHsha256abc');
    expect(html).not.toContain('QRvazadoNaLista');
    expect(html).not.toContain('/webhook/');
    for (const e of espioes) {
      expect(JSON.stringify(e.mock.calls.map((c) => c.map(String)))).not.toMatch(/TOKENsecreto|HASHsha|QRvazado/);
    }
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Números: polling da lista (15 s)', () => {
  it('a cada 15 s consulta de novo, sem mostrar "Carregando", e atualiza o status', async () => {
    const f = await abrirPagina([VENDAS]);
    vi.advanceTimersByTime(INTERVALO_LISTA_MS - 1);
    nenhumPedido();
    vi.advanceTimersByTime(1);
    f.detectChanges();
    expect(texto(el(f))).not.toContain('Carregando os números');
    pedidoLista().flush([{ ...VENDAS, status: 'conectado', telefone: '5542000' }]);
    await bombear(f);
    expect(linha(f, 4).querySelector('[data-status]')?.getAttribute('data-status')).toBe('conectado');
    expect(texto(linha(f, 4))).toContain('5542000');
    f.destroy();
  });

  it('erro no polling com a lista na tela: a lista fica, sem alerta, e o polling segue', async () => {
    const f = await abrirPagina([VENDAS]);
    vi.advanceTimersByTime(INTERVALO_LISTA_MS);
    pedidoLista().flush('x', { status: 500, statusText: 'ISE' });
    await bombear(f);
    expect(el(f).querySelector('tr[data-numero="4"]')).not.toBeNull();
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    vi.advanceTimersByTime(INTERVALO_LISTA_MS);
    pedidoLista().error(new ProgressEvent('error'));
    await bombear(f);
    expect(el(f).querySelector('tr[data-numero="4"]')).not.toBeNull();
    vi.advanceTimersByTime(INTERVALO_LISTA_MS);
    pedidoLista().flush([VENDAS, LIVRE]);
    await bombear(f);
    expect(el(f).querySelectorAll('tbody tr').length).toBe(2);
    f.destroy();
  });

  it('erro no polling com a lista vazia vira mensagem (não fica "carregando" para sempre)', async () => {
    const f = await abrirPagina(null);
    pedidoLista().flush('x', { status: 500, statusText: 'ISE' });
    await bombear(f);
    vi.advanceTimersByTime(INTERVALO_LISTA_MS);
    pedidoLista().flush('x', { status: 500, statusText: 'ISE' });
    await bombear(f);
    expect(texto(el(f))).not.toContain('Carregando os números');
    expect(el(f).querySelector('[role="alert"]')).not.toBeNull();
    f.destroy();
  });

  it('sair da tela para o polling: nenhuma requisição depois do destroy', async () => {
    const f = await abrirPagina([VENDAS]);
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_LISTA_MS * 10);
    nenhumPedido();
  });

  it('resposta atrasada da lista é descartada (a mais nova vale)', async () => {
    const f = await abrirPagina([VENDAS]);
    const servico = TestBed.inject(NumerosService);
    vi.advanceTimersByTime(INTERVALO_LISTA_MS); // polling: pedido 1
    servico.carregar(true); // ação: pedido 2
    const [velho, novo] = pedidosLista();
    expect(velho).toBeDefined();
    expect(novo).toBeDefined();
    novo.flush([{ ...VENDAS, status: 'conectado' }]);
    velho.flush([{ ...VENDAS, status: 'desconectado' }, LIVRE]);
    await bombear(f);
    expect(el(f).querySelectorAll('tbody tr').length).toBe(1);
    expect(linha(f, 4).querySelector('[data-status]')?.getAttribute('data-status')).toBe('conectado');
    f.destroy();
  });

  it('erro atrasado da carga velha não apaga a lista nova nem mostra alerta', async () => {
    const f = await abrirPagina(null);
    const servico = TestBed.inject(NumerosService);
    servico.carregar();
    const [velho, novo] = pedidosLista();
    novo.flush([PRINCIPAL]);
    velho.flush('x', { status: 500, statusText: 'ISE' });
    await bombear(f);
    expect(servico.erro()).toBeNull();
    expect(servico.carregando()).toBe(false);
    expect(el(f).querySelector('tr[data-numero="1"]')).not.toBeNull();
    f.destroy();
  });

  it('carga não silenciosa ignorada por uma mais nova silenciosa não deixa "carregando" preso', async () => {
    const f = await abrirPagina(null); // carga 1 (não silenciosa) pendente
    const servico = TestBed.inject(NumerosService);
    servico.carregar(true); // carga 2 silenciosa
    const [velho, novo] = pedidosLista();
    novo.flush([PRINCIPAL]);
    velho.flush([]);
    await bombear(f);
    expect(servico.carregando()).toBe(false);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Números: mensagens da Evolution (mensagemNumeros)', () => {
  const e502 = (corpo: unknown) => new HttpErrorResponse({ status: 502, error: corpo });

  it('502 evolution_indisponivel traduzido', () => {
    expect(mensagemNumeros(e502({ ok: false, erro: 'evolution_indisponivel' }), 'p')).toContain(
      'O serviço de conexão com o WhatsApp não respondeu',
    );
  });

  it('502 evolution_licenca traduzido para "Ative a licença da Evolution no Manager"', () => {
    expect(mensagemNumeros(e502({ ok: false, erro: 'evolution_licenca' }), 'p')).toContain(
      'O serviço de conexão com o WhatsApp está sem licença ativa',
    );
  });

  for (const corpo of ['texto', null, [], { erro: 5 }, { erro: 'nao_existe' }, { erro: '__proto__' }, { erro: 'toString' }, { erro: 'constructor' }, { erro: 'hasOwnProperty' }]) {
    it(`502 com corpo estranho ${JSON.stringify(corpo)} cai no padrão (string)`, () => {
      const m = mensagemNumeros(e502(corpo), 'Padrão');
      expect(typeof m).toBe('string');
      expect(m).toContain('Padrão');
    });
  }

  it('código da Evolution só vale no 502 (um 500 com o mesmo corpo não é traduzido)', () => {
    const e = new HttpErrorResponse({ status: 500, error: { erro: 'evolution_licenca' } });
    expect(mensagemNumeros(e, 'Padrão')).toContain('Padrão');
  });

  it('ROTULO_STATUS cobre os quatro status do contrato', () => {
    expect(Object.keys(ROTULO_STATUS).sort()).toEqual(['conectado', 'conectando', 'desconectado', 'desconhecido']);
  });

  it('motivoSemExclusao: principal e com conversas bloqueiam; livre pode', () => {
    expect(motivoSemExclusao(PRINCIPAL)).toBe('O número principal não sai');
    expect(motivoSemExclusao(VENDAS)).toBe('Tem conversas: desative');
    expect(motivoSemExclusao(LIVRE)).toBeNull();
    expect(motivoSemExclusao(numero(8, { principal: true, conversas: 0 }))).not.toBeNull();
  });
});

// -------------------------------------------------------------------------------------------
describe('Números: ações por linha', () => {
  it('Excluir desabilitado no principal, com o motivo; clicar não pergunta nem chama a API', async () => {
    const f = await abrirPagina();
    const ex = item(acoesDe(f, 'Pessoal'), 'Excluir');
    expect(ex.disabled).toBe(true);
    expect(ex.getAttribute('aria-label')).toBe('Excluir Pessoal: o número principal não sai');
    expect(texto(linha(f, 1).querySelector('td:last-child'))).toContain('O número principal não sai');
    ex.click();
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    http.expectNone((r) => r.method === 'DELETE');
    f.destroy();
  });

  it('Excluir desabilitado em número com conversas, sugerindo desativar', async () => {
    const f = await abrirPagina();
    const ex = item(acoesDe(f, 'João - Vendas'), 'Excluir');
    expect(ex.disabled).toBe(true);
    expect(ex.getAttribute('title')).toBe('Tem conversas: desative');
    expect(texto(linha(f, 4).querySelector('td:last-child'))).toContain('Tem conversas: desative');
    ex.click();
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    http.expectNone((r) => r.method === 'DELETE');
    f.destroy();
  });

  it('Excluir permitido: pede confirmação; cancelar não chama a API', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'Livre'), 'Excluir').click();
    await bombear(f);
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Excluir número');
    expect(confirmacao.perguntas[0].mensagem).toContain('atend-livre');
    confirmacao.responder(false);
    await bombear(f);
    http.expectNone((r) => r.method === 'DELETE');
    f.destroy();
  });

  it('Excluir confirmado: DELETE, aviso e lista recarregada', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'Livre'), 'Excluir').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/numeros/7').flush({ ok: true });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Livre excluído.');
    pedidoLista().flush([PRINCIPAL, VENDAS]);
    await bombear(f);
    expect(el(f).querySelector('tr[data-numero="7"]')).toBeNull();
    f.destroy();
  });

  it('Excluir com 409 do backend (ganhou conversas no meio-tempo): aviso de erro e recarga', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'Livre'), 'Excluir').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http
      .expectOne('/api/numeros/7')
      .flush({ detail: 'Número tem conversas: desative com ativo=false' }, { status: 409, statusText: 'Conflict' });
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|') && a.includes('desative'))).toBe(true);
    pedidoLista().flush([PRINCIPAL, VENDAS, { ...LIVRE, conversas: 1 }]);
    await bombear(f);
    // As ações voltam a funcionar (não ficou ocupado)
    expect(aguarde(f, 'Livre')).toBeNull();
    expect(item(acoesDe(f, 'Livre'), 'Reconectar').disabled).toBe(false);
    f.destroy();
  });

  it('Excluir com 502 evolution_indisponivel: aviso traduzido', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'Livre'), 'Excluir').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http
      .expectOne('/api/numeros/7')
      .flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|') && a.includes('O serviço de conexão com o WhatsApp não respondeu'))).toBe(true);
    pedidosLista().forEach((r) => r.flush([PRINCIPAL, VENDAS, LIVRE]));
    f.destroy();
  });

  it('Desconectar pede confirmação; cancelar não chama a API', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'Pessoal'), 'Desconectar').click();
    await bombear(f);
    expect(confirmacao.perguntas[0].titulo).toBe('Desconectar número');
    expect(confirmacao.perguntas[0].confirmar).toBe('Desconectar');
    confirmacao.responder(false);
    await bombear(f);
    http.expectNone((r) => r.method === 'POST');
    f.destroy();
  });

  it('Desconectar confirmado: POST, aviso, recarga da lista e do status do topo', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'Pessoal'), 'Desconectar').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    const r = http.expectOne('/api/numeros/1/desconectar');
    expect(r.request.method).toBe('POST');
    // Ocupado: a linha mostra só o "Aguarde", desabilitado, enquanto espera
    expect(aguarde(f, 'Pessoal')!.disabled).toBe(true);
    expect(aguarde(f, 'Pessoal')!.getAttribute('aria-busy')).toBe('true');
    expect(acoesDe(f, 'Pessoal').length).toBe(1);
    r.flush({ ...PRINCIPAL, status: 'desconectado' });
    await bombear(f);
    expect(avisos()).toContain('sucesso|Pessoal desconectado.');
    expect(statusFalso.atualizar).toHaveBeenCalled();
    pedidoLista().flush([{ ...PRINCIPAL, status: 'desconectado' }]);
    await bombear(f);
    expect(linha(f, 1).querySelector('[data-status]')?.getAttribute('data-status')).toBe('desconectado');
    f.destroy();
  });

  it('Desconectar com 502 evolution_licenca: aviso traduzido e a linha sai do ocupado', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'Pessoal'), 'Desconectar').click();
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http
      .expectOne('/api/numeros/1/desconectar')
      .flush({ ok: false, erro: 'evolution_licenca' }, { status: 502, statusText: 'Bad Gateway' });
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|') && a.includes('O serviço de conexão com o WhatsApp está sem licença ativa'))).toBe(true);
    expect(aguarde(f, 'Pessoal')).toBeNull();
    expect(item(acoesDe(f, 'Pessoal'), 'Desconectar').disabled).toBe(false);
    f.destroy();
  });

  it('Desativar: PATCH ativo=false; número inativo oferece "Ativar"', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'João - Vendas'), 'Desativar').click();
    await bombear(f);
    confirmacao.responder(true); // Spec 37 (D4): desativar pede confirmação
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'PATCH' && x.url === '/api/numeros/4');
    expect(r.request.body).toEqual({ ativo: false });
    r.flush({ ...VENDAS, ativo: false });
    await bombear(f);
    expect(avisos()).toContain('sucesso|João - Vendas desativado.');
    pedidoLista().flush([PRINCIPAL, { ...VENDAS, ativo: false }, LIVRE]);
    await bombear(f);
    const ativar = item(acoesDe(f, 'João - Vendas'), 'Ativar');
    ativar.click();
    await bombear(f);
    const r2 = http.expectOne((x) => x.method === 'PATCH' && x.url === '/api/numeros/4');
    expect(r2.request.body).toEqual({ ativo: true });
    r2.flush({ ...VENDAS, ativo: true });
    await bombear(f);
    pedidosLista().forEach((x) => x.flush([PRINCIPAL, VENDAS, LIVRE]));
    f.destroy();
  });

  it('Reconectar: POST e abre o modal do QR com o número e o QR novo', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'João - Vendas'), 'Reconectar').click();
    await bombear(f);
    const qr = { base64: 'data:image/png;base64,NOVO', expira_em: 'x' };
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/numeros/4/reconectar').flush({ status: 'conectando', qr });
    await bombear(f);
    expect(dialogos.abertos.length).toBe(1);
    expect(dialogos.abertos[0].componente).toBe(QrDialog);
    expect(dialogos.abertos[0].opcoes['contexto']).toEqual({ numero: VENDAS, qr, desligado: false });
    // Fechar o modal conectado recarrega a lista e o status do topo
    dialogos.abertos[0].fechar.next('conectado');
    dialogos.abertos[0].fechar.complete();
    await bombear(f);
    pedidoLista().flush([PRINCIPAL, { ...VENDAS, status: 'conectado' }, LIVRE]);
    expect(statusFalso.atualizar).toHaveBeenCalled();
    f.destroy();
  });

  it('Reconectar com 502 evolution_indisponivel: aviso traduzido e nenhum modal', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'João - Vendas'), 'Reconectar').click();
    await bombear(f);
    http
      .expectOne('/api/numeros/4/reconectar')
      .flush({ ok: false, erro: 'evolution_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    await bombear(f);
    expect(dialogos.abrir).not.toHaveBeenCalled();
    expect(avisos().some((a) => a.startsWith('erro|') && a.includes('O serviço de conexão com o WhatsApp não respondeu'))).toBe(true);
    f.destroy();
  });

  it('Reconectar quando já está conectado: aviso e nenhum modal', async () => {
    const f = await abrirPagina();
    // Spec 38 (D9): Reconectar só existe sem conexão; a lista pode estar atrasada em relação ao celular
    item(acoesDe(f, 'João - Vendas'), 'Reconectar').click();
    await bombear(f);
    http.expectOne('/api/numeros/4/reconectar').flush({ status: 'conectado', qr: null });
    await bombear(f);
    expect(dialogos.abrir).not.toHaveBeenCalled();
    expect(avisos()).toContain('sucesso|João - Vendas já está conectado.');
    pedidosLista().forEach((x) => x.flush([PRINCIPAL, VENDAS, LIVRE]));
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Números: Conectar novo (página)', () => {
  function clicarConectar(f: ComponentFixture<unknown>): void {
    Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Conectar novo')!.click();
  }

  it('abre o formulário uma vez só, mesmo com dois cliques rápidos', async () => {
    const f = await abrirPagina([]);
    clicarConectar(f);
    clicarConectar(f);
    await bombear(f);
    expect(dialogos.abrir).toHaveBeenCalledTimes(1);
    expect(dialogos.abertos[0].componente).toBe(NovoNumeroDialog);
    f.destroy();
  });

  it('criado conectando: recarrega a lista e abre o modal do QR com o QR recebido', async () => {
    const f = await abrirPagina([]);
    clicarConectar(f);
    const criado: NumeroCriado = {
      numero: { ...LIVRE, apelido: 'Novo 🎉' },
      qr: { base64: 'data:image/png;base64,PRIMEIRO', expira_em: 'x' },
    };
    dialogos.abertos[0].fechar.next(criado);
    dialogos.abertos[0].fechar.complete();
    await bombear(f);
    pedidoLista().flush([criado.numero]);
    expect(dialogos.abertos.length).toBe(2);
    expect(dialogos.abertos[1].componente).toBe(QrDialog);
    expect(dialogos.abertos[1].opcoes['contexto']).toEqual({ numero: criado.numero, qr: criado.qr, desligado: true });
    f.destroy();
  });

  it('cancelar o formulário: nada acontece e dá para abrir de novo', async () => {
    const f = await abrirPagina([]);
    clicarConectar(f);
    dialogos.abertos[0].fechar.next(undefined);
    dialogos.abertos[0].fechar.complete();
    await bombear(f);
    nenhumPedido();
    clicarConectar(f);
    expect(dialogos.abrir).toHaveBeenCalledTimes(2);
    f.destroy();
  });

  it('enquanto o modal do QR está aberto, Reconectar de outra linha não abre outro modal', async () => {
    const f = await abrirPagina();
    item(acoesDe(f, 'João - Vendas'), 'Reconectar').click();
    await bombear(f);
    http.expectOne('/api/numeros/4/reconectar').flush({ status: 'conectando', qr: null });
    await bombear(f);
    expect(dialogos.abrir).toHaveBeenCalledTimes(1);
    item(acoesDe(f, 'Livre'), 'Reconectar').click();
    await bombear(f);
    http.expectNone('/api/numeros/7/reconectar');
    expect(dialogos.abrir).toHaveBeenCalledTimes(1);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('NovoNumeroDialog (formulário)', () => {
  function criarDialogo(): ComponentFixture<NovoNumeroDialog> {
    const f = TestBed.createComponent(NovoNumeroDialog);
    f.detectChanges();
    return f;
  }

  function campo(f: ComponentFixture<unknown>, id: string): HTMLInputElement {
    return el(f).querySelector<HTMLInputElement>(`#${id}`)!;
  }

  function digitar(f: ComponentFixture<unknown>, id: string, valor: string): void {
    const c = campo(f, id);
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    c.dispatchEvent(new Event('blur'));
    f.detectChanges();
  }

  function enviar(f: ComponentFixture<unknown>): HTMLButtonElement {
    return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button[type="submit"]'))[0];
  }

  function submeter(f: ComponentFixture<unknown>): void {
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
  }

  function postar(): TestRequest {
    return http.expectOne((r) => r.method === 'POST' && r.url === '/api/numeros/conectar-novo');
  }

  it('campos vazios: Conectar habilitado (Spec 37, D1) e submit não chama a API', () => {
    const f = criarDialogo();
    expect(enviar(f).disabled).toBe(false);
    submeter(f);
    nenhumPedido();
  });

  it('apelido só com espaços é inválido', () => {
    const f = criarDialogo();
    digitar(f, 'novo-numero-instancia', 'atend-joao');
    digitar(f, 'novo-numero-apelido', '   \t  ');
    expect(enviar(f).disabled).toBe(false); // Spec 37 (D1)
    expect(texto(el(f))).toContain('Informe o apelido.');
    submeter(f);
    nenhumPedido();
  });

  for (const ruim of ['Atend-Joao', 'atend joao', 'atend.joao', 'atênd', 'a'.repeat(41), ' atend', '../x', 'atend@joao']) {
    it(`instância "${ruim.length > 20 ? ruim.slice(0, 10) + '…' : ruim}" é recusada antes de chamar a API`, () => {
      const f = criarDialogo();
      digitar(f, 'novo-numero-instancia', ruim);
      digitar(f, 'novo-numero-apelido', 'João');
      expect(enviar(f).disabled).toBe(false); // Spec 37 (D1)
      expect(texto(el(f))).toContain('Use só letras minúsculas');
      submeter(f);
      nenhumPedido();
    });
  }

  it('sucesso: envia instância e apelido aparado (emoji preservado) e fecha com o criado', () => {
    const f = criarDialogo();
    digitar(f, 'novo-numero-instancia', 'atend-joao_2');
    digitar(f, 'novo-numero-apelido', '  João 🚀 - Vendas  ');
    expect(enviar(f).disabled).toBe(false);
    submeter(f);
    const r = postar();
    expect(r.request.body).toEqual({ instancia: 'atend-joao_2', apelido: 'João 🚀 - Vendas' });
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
    // Enviando: botão desabilitado; segundo submit não manda outro POST
    expect(enviar(f).disabled).toBe(true);
    submeter(f);
    http.expectNone('/api/numeros/conectar-novo');
    const criado: NumeroCriado = { numero: { ...LIVRE, apelido: 'João 🚀 - Vendas' }, qr: null };
    r.flush(criado, { status: 201, statusText: 'Created' });
    expect(ref.fechar).toHaveBeenCalledWith(criado);
  });

  it('409: mensagem própria de instância já existente, formulário continua editável', () => {
    const f = criarDialogo();
    digitar(f, 'novo-numero-instancia', 'atend-joao');
    digitar(f, 'novo-numero-apelido', 'João');
    submeter(f);
    postar().flush({ detail: 'Conexão já existe' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toBe(
      'Já existe uma conexão com esse identificador, nesta instalação ou no serviço de WhatsApp. Escolha outro.',
    );
    expect(ref.fechar).not.toHaveBeenCalled();
    expect(enviar(f).disabled).toBe(false);
    // Corrige e tenta de novo
    digitar(f, 'novo-numero-instancia', 'atend-joao2');
    submeter(f);
    postar().flush({ numero: LIVRE, qr: null });
    expect(ref.fechar).toHaveBeenCalled();
  });

  it('422 com a lista de validação do FastAPI: mostra campo e mensagem', () => {
    const f = criarDialogo();
    digitar(f, 'novo-numero-instancia', 'atend-joao');
    digitar(f, 'novo-numero-apelido', 'João');
    submeter(f);
    postar().flush(
      { detail: [{ loc: ['body', 'apelido'], msg: 'apelido vazio', type: 'value_error' }] },
      { status: 422, statusText: 'Unprocessable' },
    );
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('apelido: apelido vazio');
    expect(ref.fechar).not.toHaveBeenCalled();
  });

  it('422 com detail string', () => {
    const f = criarDialogo();
    digitar(f, 'novo-numero-instancia', 'atend-joao');
    digitar(f, 'novo-numero-apelido', 'João');
    submeter(f);
    postar().flush({ detail: 'instância inválida' }, { status: 422, statusText: 'Unprocessable' });
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('instância inválida');
  });

  for (const [codigo, esperado] of [
    ['evolution_indisponivel', 'O serviço de conexão com o WhatsApp não respondeu'],
    ['evolution_licenca', 'O serviço de conexão com o WhatsApp está sem licença ativa'],
  ] as const) {
    it(`502 ${codigo}: mensagem traduzida`, () => {
      const f = criarDialogo();
      digitar(f, 'novo-numero-instancia', 'atend-joao');
      digitar(f, 'novo-numero-apelido', 'João');
      submeter(f);
      postar().flush({ ok: false, erro: codigo }, { status: 502, statusText: 'Bad Gateway' });
      f.detectChanges();
      expect(texto(el(f).querySelector('[role="alert"]'))).toContain(esperado);
      expect(enviar(f).disabled).toBe(false);
    });
  }

  it('sem conexão (status 0): mensagem de rede, sem travar', () => {
    const f = criarDialogo();
    digitar(f, 'novo-numero-instancia', 'atend-joao');
    digitar(f, 'novo-numero-apelido', 'João');
    submeter(f);
    postar().error(new ProgressEvent('error'));
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Sem conexão com o servidor.');
    expect(enviar(f).disabled).toBe(false);
  });

  it('Cancelar fecha sem resultado', () => {
    const f = criarDialogo();
    Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Cancelar')!.click();
    expect(ref.fechar).toHaveBeenCalledTimes(1);
    expect(ref.fechar.mock.calls[0][0]).toBeUndefined();
    nenhumPedido();
  });
});
