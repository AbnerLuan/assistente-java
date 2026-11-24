// QA da spec 31 (painel), CA31.10 na Sombra e na Configuração do número: nenhum jid como texto visível
// (só no title); cabeçalho dos cartões com telefone legível; tabelas de bloqueios e de telefones autorizados
// de comandos; aria-label e diálogo de "Desbloquear"; a chamada ao servidor continua com o jid.
// Ataques: telefone malformado, só jid (@lid, grupo), vazio, unicode. API simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { Bloqueio, ConfigAtendimento, Numero, ResumoSugestoes, Status, Sugestao } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { ConfigNumeroPage } from '../test/harness-config-numero';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, SombraService } from './sombra.service';

@Component({ template: '' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil: 'ATENDIMENTO',
  } as Status);
  readonly erro = signal(false);
  atualizar(): void {}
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
}

const SOMBRA = '/api/atendimento/sugestoes';
const NUM = '/api/atendimento/numeros';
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
function numero(id: number, apelido: string): Numero {
  return {
    id, instancia: `atend-${id}`, apelido, telefone: null, status: 'conectado', status_em: null,
    principal: false, ativo: true, destino_padrao: null, conversas: 0,
  };
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// ==========================================================================================
function sugestao(id: number, extra: Partial<Sugestao> = {}): Sugestao {
  return {
    id, conversa_id: 100 + id, numero_id: 2, numero_apelido: 'Loja Exemplo', nome_cliente: 'Ana Exemplo',
    telefone: '5542999998888', mensagens_cliente: ['Oi'], acao: 'responder', mensagens: ['Olá'], motivo: null,
    mensagem_cliente: null, erro: null, http_status: 200, duracao_ms: 1200, provedor: 'empresa',
    iniciado_em: '2026-10-16T14:30:00', concluido_em: '2026-10-16T14:30:01', resposta_atendente: null,
    respondida_em: null, avaliacao: null, avaliacao_nota: null, ...extra,
  };
}
const RESUMO: ResumoSugestoes = {
  total: 1, responder: 1, nao_responder: 0, transferir: 0, falhas: 0, avaliadas: 0, boa: 0, aceitavel: 0, ruim: 0,
  duracao_media_ms: 1200,
};

async function abrirSombra(lista: Sugestao[]): Promise<ComponentFixture<SombraPage>> {
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush([numero(2, 'Loja Exemplo')]));
  http.expectOne((r) => r.method === 'GET' && r.url === SOMBRA).flush(lista);
  http.expectOne((r) => r.method === 'GET' && r.url === `${SOMBRA}/resumo`).flush(RESUMO);
  await bombear(f);
  return f;
}

describe('CA31.10 Sombra: cabeçalho dos cartões', () => {
  it('CA31.10_telefone_so_com_digitos_vira_legivel_e_o_original_fica_no_title', async () => {
    const f = await abrirSombra([sugestao(1)]);
    const tel = el(f).querySelector<HTMLElement>('.sombra__telefone')!;
    expect(texto(tel)).toBe('42 99999-8888');
    expect(tel.getAttribute('title')).toBe('5542999998888');
    expect(el(f).querySelector('header code')).toBeNull();
    f.destroy();
  });

  it('CA31.10_sem_telefone_aparece_o_jid_convertido_e_valores_estranhos_como_vieram', async () => {
    const f = await abrirSombra([
      sugestao(1, { telefone: '5542999998888@s.whatsapp.net', nome_cliente: null }),
      sugestao(2, { telefone: '123456@lid', nome_cliente: null }),
      sugestao(3, { telefone: '120363000000000000@g.us', nome_cliente: 'Grupo 🌸' }),
      sugestao(4, { telefone: '', nome_cliente: 'Sem telefone' }),
      sugestao(5, { telefone: '+55 (42) 9999-8888 مرحبا', nome_cliente: 'Malformado' }),
    ]);
    const tels = Array.from(el(f).querySelectorAll<HTMLElement>('.sombra__telefone')).map(texto);
    expect(tels).toEqual(['42 99999-8888', 'Contato sem telefone', '120363000000000000@g.us', '', '+55 (42) 9999-8888 مرحبا']);
    const grupos = Array.from(el(f).querySelectorAll('[role="group"][aria-label^="Avaliação da sugestão de"]')).map(
      (g) => g.getAttribute('aria-label'),
    );
    expect(grupos[0]).toBe('Avaliação da sugestão de 42 99999-8888');
    expect(grupos[1]).toBe('Avaliação da sugestão de Contato sem telefone');
    expect(texto(el(f).querySelector('header'))).not.toContain('@s.whatsapp.net');
    f.destroy();
  });
});

// ==========================================================================================
function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 2, modo: 'desligado', agente_id: null, limite_diario_usd: null, agrupamento_s: 8, carencia_s: 120,
    retorno_ia_min: 30, horario_json: '{}', fuso: 'America/Sao_Paulo', max_respostas_hora: 30, max_turnos_ia: 12,
    grupo_interno_jid: null, alerta_sem_resposta_min: 10, mensagem_transferencia: 'Vou chamar um atendente.',
    atualizado_em: '2026-10-20T09:00:00', endpoint_configurado: true, provedor: 'empresa', provedor_configurado: true,
    papel: 'comandos', comandos_autorizados: [], gateway_ativo: true, ...extra,
  };
}
function bloqueio(jid: string, motivo: string | null = 'colega'): Bloqueio {
  return { numero_id: 2, jid, motivo, criado_em: '2026-10-15T10:00:00' };
}

async function abrirConfig(c: ConfigAtendimento, b: Bloqueio[]): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', 2);
  await bombear(f);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([numero(2, 'Loja Centro')]));
  http.match((r) => r.url === '/api/atendimento/comandos').forEach((r) => r.flush({ numero_id: 2, gateway_ativo: true }));
  http.expectOne((r) => r.method === 'GET' && r.url === `${NUM}/2/config`).flush(c);
  http.expectOne((r) => r.method === 'GET' && r.url === `${NUM}/2/bloqueios`).flush(b);
  await bombear(f);
  return f;
}

describe('CA31.10 Configuração do número: bloqueios e autorizados', () => {
  const B1 = '5542999990001@s.whatsapp.net';

  it('CA31.10_tabela_de_bloqueios_mostra_telefone_e_o_jid_so_no_title', async () => {
    const f = await abrirConfig(config(), [
      bloqueio(B1),
      bloqueio('987@lid', null),
      bloqueio('Fulano 🌸 مرحبا', 'x'),
    ]);
    const celulas = Array.from(el(f).querySelectorAll<HTMLElement>('td.aba__jid'));
    expect(celulas.map(texto)).toEqual(['42 99999-0001', 'Contato sem telefone', 'Fulano 🌸 مرحبا']);
    expect(celulas[0].querySelector('span')!.getAttribute('title')).toBe(B1);
    expect(celulas[0].querySelector('code')).toBeNull();
    const rotulos = Array.from(el(f).querySelectorAll('button[aria-label^="Desbloquear "]')).map((b) => b.getAttribute('aria-label'));
    expect(rotulos).toEqual(['Desbloquear 42 99999-0001', 'Desbloquear Contato sem telefone', 'Desbloquear Fulano 🌸 مرحبا']);
    expect(el(f).textContent).not.toContain('@s.whatsapp.net');
    f.destroy();
  });

  it('CA31.10_dialogo_de_desbloquear_usa_o_telefone_e_o_DELETE_continua_com_o_jid', async () => {
    const f = await abrirConfig(config(), [bloqueio(B1)]);
    el(f).querySelector<HTMLButtonElement>('button[aria-label^="Desbloquear "]')!.click();
    await bombear(f, 1);
    expect(confirmacao.perguntas[0].titulo).toBe('Desbloquear contato');
    expect(confirmacao.perguntas[0].mensagem).toContain('42 99999-0001');
    expect(confirmacao.perguntas[0].mensagem).not.toContain('@s.whatsapp.net');
    confirmacao.respostas[0].next(true);
    confirmacao.respostas[0].complete();
    await bombear(f, 1);
    const del: TestRequest = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`${NUM}/2/bloqueios/${encodeURIComponent(B1)}`);
    del.flush(null, { status: 204, statusText: 'No Content' });
    f.destroy();
  });

  it('CA31.10_telefones_autorizados_de_comandos_aparecem_legiveis_com_o_original_no_title', async () => {
    const f = await abrirConfig(config({ comandos_autorizados: ['5542999998888', '554299998888', 'abc', ''] }), []);
    const linhas = Array.from(el(f).querySelectorAll<HTMLElement>('tr[data-autorizado]'));
    expect(linhas.map((l) => texto(l.querySelector('td.aba__jid')))).toEqual([
      '42 99999-8888', '42 9999-8888', 'abc', '',
    ]);
    expect(linhas[0].querySelector('td.aba__jid span')!.getAttribute('title')).toBe('5542999998888');
    expect(linhas[0].getAttribute('data-autorizado')).toBe('5542999998888');
    expect(el(f).querySelector('td.aba__jid code')).toBeNull();
    f.destroy();
  });

  it('CA31.10_sem_bloqueios_nem_autorizados_nao_quebra', async () => {
    const f = await abrirConfig(config(), []);
    expect(el(f).querySelectorAll('td.aba__jid')).toHaveLength(0);
    f.destroy();
  });
});
