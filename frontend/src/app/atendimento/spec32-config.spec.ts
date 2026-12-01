// QA da spec 32 (painel): configuração do número (ConfigNumeroPage).
// CA32.1 (guard de saída, troca de número, beforeunload), CA32.2 (o que conta como alteração), CA32.3
// (tag e Salvar no cabeçalho), CA32.4 (confirmar antes de ligar a IA), CA32.5 (bloquear confirma).
// API simulada e diálogo simulado; dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subject } from 'rxjs';
import { Bloqueio, ConfigAtendimento, Eu, ModoAtendimento, Numero } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { ROTULO_MODO } from './atendimento.service';
import { ConfigNumeroPage, enviarFormDoTeste } from '../test/harness-config-numero';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/numeros';

function config(extra: Partial<ConfigAtendimento> = {}): ConfigAtendimento {
  return {
    numero_id: 1,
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
    endpoint_configurado: true,
    ...extra,
  };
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

async function bombear(f: { detectChanges(): void }, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function responderCarga(id: number, c: ConfigAtendimento, b: Bloqueio[] = []): void {
  http
    .match((r) => r.url === '/api/numeros')
    .forEach((r) => r.flush([numero(1, 'Loja 🏪 Centro'), numero(2, 'Outra')]));
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/${id}/config`).flush({ ...c, numero_id: id });
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/${id}/bloqueios`).flush(b);
}

async function abrir(c: ConfigAtendimento = config()): Promise<ComponentFixture<ConfigNumeroPage>> {
  const f = TestBed.createComponent(ConfigNumeroPage);
  f.componentRef.setInput('numeroId', c.numero_id);
  await bombear(f);
  responderCarga(c.numero_id, c);
  await bombear(f);
  return f;
}

async function abrirNaRota(id: number, c: ConfigAtendimento = config()): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(`/atendimento/numeros/${id}`);
  await bombear(h);
  responderCarga(id, c);
  await bombear(h);
  return h;
}

function digitar(f: object, seletor: string, valor: string): void {
  const raiz = ('routeNativeElement' in f ? f.routeNativeElement : (f as { nativeElement: unknown }).nativeElement) as HTMLElement;
  const i = raiz.querySelector<HTMLInputElement>(seletor);
  if (!i) throw new Error(`campo ${seletor} não encontrado`);
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

// Colar um número inteiro num campo vazio (o evento de colagem do navegador): é o que tira o 55 do Brasil
function colar(f: object, seletor: string, valor: string): void {
  const i = (('routeNativeElement' in f ? f.routeNativeElement : (f as { nativeElement: unknown }).nativeElement) as HTMLElement).querySelector<HTMLInputElement>(seletor)!;
  i.value = valor;
  i.dispatchEvent(new InputEvent('input', { inputType: 'insertFromPaste' }));
}

function escolher(f: { nativeElement: unknown }, seletor: string, valor: string): void {
  const s = (f.nativeElement as HTMLElement).querySelector<HTMLSelectElement>(seletor)!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

function enviar(f: ComponentFixture<unknown>): void {
  // Spec 38: um formulário por aba; vale o da aba que o teste acabou de mexer
  enviarFormDoTeste(el(f));
}

function enviarBloqueio(f: ComponentFixture<unknown>): void {
  el(f).querySelector<HTMLFormElement>('form[aria-label="Bloquear contato"]')!.dispatchEvent(new Event('submit', { cancelable: true }));
}

function tag(f: { nativeElement: unknown }): HTMLElement | null {
  return (f.nativeElement as HTMLElement).querySelector('[data-alteracoes-pendentes]');
}

// Spec 38: o Salvar do cabeçalho não existe mais; cada aba tem o dela, ao lado da tag de alterações pendentes.
function salvarCabecalho(f: { nativeElement: unknown }): HTMLButtonElement | null {
  const t = tag(f);
  return t ? t.closest('form')!.querySelector<HTMLButtonElement>('button[type=submit]') : null;
}

function put(): TestRequest {
  return http.expectOne((r) => r.method === 'PUT' && r.url.endsWith('/config'));
}

function master(): void {
  TestBed.inject(EuService).definirMaster();
}

function soVer(): Eu {
  return {
    tipo: 'usuario',
    id: 9,
    login: 'leitor',
    nome: 'Leitor',
    trocar_senha: false,
    permissoes: { atendimento_conversas: 'ver', atendimento_config: 'ver', atendimento_bloqueios: 'ver' },
  } as unknown as Eu;
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  confirmacao = new ConfirmacaoFalsa();
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [
          {
            path: 'atendimento/numeros/:numeroId',
            component: ConfigNumeroPage,
            canDeactivate: [alteracoesPendentesGuard],
          },
          { path: '**', component: Vazio },
        ],
        withComponentInputBinding(),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  master();
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Spec 32 CA32.2: o que conta como alteração', () => {
  it('CA32_2_falso_ao_carregar_verdadeiro_ao_mudar_e_falso_ao_voltar_ao_valor', async () => {
    const f = await abrir();
    const tela = f.componentInstance;
    expect(tela.alteracoesPendentes()).toBe(false);
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    expect(tela.alteracoesPendentes()).toBe(true);
    digitar(f, '#config-carencia_s', '120');
    await bombear(f);
    expect(tela.alteracoesPendentes()).toBe(false);
    f.destroy();
  });

  it('CA32_2_so_o_modo_conta_e_voltar_ao_modo_carregado_desfaz', async () => {
    const f = await abrir();
    escolher(f, '#config-modo', 'sombra');
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    escolher(f, '#config-modo', 'desligado');
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    f.destroy();
  });

  it('CA32_2_qualquer_outro_campo_conta_mensagem_fuso_agrupamento', async () => {
    for (const [seletor, valor] of [
      ['#config-mensagem_transferencia', 'Já te chamo 🙏'],
      ['#config-fuso', 'America/Manaus'],
      ['#config-agrupamento_s', '15'],
      ['#config-max_respostas_hora', '5'],
    ] as const) {
      const f = await abrir();
      if (seletor === '#config-fuso') escolher(f, seletor, valor); // Spec 38: o fuso é um select
      else digitar(f, seletor, valor);
      await bombear(f);
      expect(f.componentInstance.alteracoesPendentes(), seletor).toBe(true);
      f.destroy();
    }
  });

  it('CA32_2_texto_nao_incluido_de_feriado_e_de_contato_a_bloquear_nao_conta', async () => {
    const f = await abrir();
    digitar(f, '#config-feriado', '2026-12-25');
    colar(f, '#bloqueio-jid', '5542999990000');
    digitar(f, '#bloqueio-motivo', 'colega');
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(tag(f)).toBeNull();
    f.destroy();
  });

  it('CA32_2_falso_logo_depois_de_salvar', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    enviar(f);
    await bombear(f);
    put().flush(config({ carencia_s: 60 }));
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(tag(f)).toBeNull();
    f.destroy();
  });

  it('CA32_2_erro_ao_salvar_mantem_a_alteracao_pendente', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    enviar(f);
    await bombear(f);
    put().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    f.destroy();
  });

  it('CA32_2_so_leitura_nunca_tem_alteracao', async () => {
    TestBed.inject(EuService).eu.set(soVer());
    const f = await abrir();
    escolher(f, '#config-modo', 'sombra'); // o select está desabilitado, mas o evento forçado não vale
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    expect(tag(f)).toBeNull();
    expect(salvarCabecalho(f)).toBeNull();
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 32 CA32.1: aviso ao sair', () => {
  it('CA32_1_com_alteracao_sair_pergunta_e_continuar_editando_fica_com_os_valores', async () => {
    const h = await abrirNaRota(1);
    digitar(h,'#config-carencia_s', '77');
    await bombear(h);
    const nav = h.navigateByUrl('/outra-tela');
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Descartar alterações?');
    expect(confirmacao.perguntas[0].confirmar).toBe('Descartar e sair');
    expect(confirmacao.perguntas[0].cancelar).toBe('Continuar editando');
    confirmacao.responder(false);
    await nav;
    await bombear(h);
    expect(TestBed.inject(Router).url).toBe('/atendimento/numeros/1');
    expect((h.routeNativeElement as HTMLElement).querySelector<HTMLInputElement>('#config-carencia_s')!.value).toBe(
      '77',
    );
  });

  it('CA32_1_descartar_e_sair_navega', async () => {
    const h = await abrirNaRota(1);
    digitar(h,'#config-carencia_s', '77');
    await bombear(h);
    const nav = h.navigateByUrl('/outra-tela');
    await bombear(h);
    confirmacao.responder(true);
    await nav;
    expect(TestBed.inject(Router).url).toBe('/outra-tela');
  });

  it('CA32_1_sem_alteracao_navega_sem_perguntar', async () => {
    const h = await abrirNaRota(1);
    await h.navigateByUrl('/outra-tela');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/outra-tela');
  });

  it('CA32_1_depois_de_salvar_navega_sem_perguntar', async () => {
    const h = await abrirNaRota(1);
    digitar(h,'#config-carencia_s', '60');
    await bombear(h);
    enviarFormDoTeste(h.routeNativeElement as HTMLElement);
    await bombear(h);
    put().flush(config({ carencia_s: 60 }));
    await bombear(h);
    await h.navigateByUrl('/outra-tela');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
  });

  it('CA32_1_so_leitura_navega_sem_perguntar', async () => {
    TestBed.inject(EuService).eu.set(soVer());
    const h = await abrirNaRota(1);
    digitar(h,'#config-carencia_s', '60');
    await bombear(h);
    await h.navigateByUrl('/outra-tela');
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/outra-tela');
  });

  it('CA32_1_trocar_de_numero_1_para_2_com_alteracao_pergunta_e_continuar_mantem_o_1', async () => {
    const h = await abrirNaRota(1);
    digitar(h,'#config-carencia_s', '77');
    await bombear(h);
    const nav = h.navigateByUrl('/atendimento/numeros/2');
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(1);
    confirmacao.responder(false);
    await nav;
    await bombear(h);
    http.expectNone((r) => r.url === `${BASE}/2/config`);
    expect(TestBed.inject(Router).url).toBe('/atendimento/numeros/1');
    expect((h.routeNativeElement as HTMLElement).querySelector<HTMLInputElement>('#config-carencia_s')!.value).toBe(
      '77',
    );
  });

  it('CA32_1_trocar_de_numero_descartando_carrega_o_2_sem_a_alteracao_do_1', async () => {
    const h = await abrirNaRota(1);
    digitar(h,'#config-carencia_s', '77');
    await bombear(h);
    const nav = h.navigateByUrl('/atendimento/numeros/2');
    await bombear(h);
    confirmacao.responder(true);
    await nav;
    await bombear(h);
    responderCarga(2, config({ numero_id: 2 }));
    await bombear(h);
    expect(TestBed.inject(Router).url).toBe('/atendimento/numeros/2');
    expect((h.routeNativeElement as HTMLElement).querySelector<HTMLInputElement>('#config-carencia_s')!.value).toBe(
      '120',
    );
    expect((h.routeNativeElement as HTMLElement).querySelector('[data-alteracoes-pendentes]')).toBeNull();
  });

  it('CA32_1_beforeunload_so_e_barrado_com_alteracao', async () => {
    const f = await abrir();
    const antes = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(antes);
    expect(antes.defaultPrevented).toBe(false);
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    const depois = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(depois);
    expect(depois.defaultPrevented).toBe(true);
    f.destroy();
    // com a tela destruída, o listener do host sai
    const fora = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(fora);
    expect(fora.defaultPrevented).toBe(false);
  });

  it('CA32_1_perguntarDescarte_usa_o_dialogo_do_atendimento', async () => {
    const f = await abrir();
    f.componentInstance.perguntarDescarte({ titulo: 't', mensagem: 'm', confirmar: 'ok' }).subscribe();
    expect(confirmacao.perguntar).toHaveBeenCalledTimes(1);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 32 CA32.3: tag e Salvar no cabeçalho', () => {
  it('CA32_3_sem_alteracao_nao_aparece_e_com_alteracao_aparece_com_tag_e_botao', async () => {
    const f = await abrir();
    expect(tag(f)).toBeNull();
    expect(salvarCabecalho(f)).toBeNull();
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    expect(texto(tag(f))).toBe('Alterações não salvas');
    expect(tag(f)!.classList.contains('otz-tag--andamento')).toBe(true);
    expect(tag(f)!.querySelector('i.pi-pencil')).not.toBeNull();
    const b = salvarCabecalho(f)!;
    expect(texto(b)).toBe('Salvar');
    expect(b.getAttribute('type')).toBe('submit');
    // Spec 38: o Salvar é o da aba (Limites e passagem), dentro do formulário dela
    expect(b.closest('form')!.id).toBe('aba-limites-form');
    expect(b.disabled).toBe(false);
    f.destroy();
  });

  it('CA32_3_o_salvar_da_aba_envia_so_os_campos_dela (Spec 38: sem Salvar no cabeçalho)', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', '60');
    digitar(f, '#config-mensagem_transferencia', 'Um atendente já vem 🙏');
    await bombear(f);
    expect(el(f).querySelector('[data-salvar-cabecalho]')).toBeNull();
    salvarCabecalho(f)!.click();
    await bombear(f);
    const r = put();
    expect(r.request.body).toEqual({
      carencia_s: 60,
      mensagem_transferencia: 'Um atendente já vem 🙏',
    });
    r.flush(config());
    f.destroy();
  });

  it('CA32_3_a_tag_e_o_salvar_vao_na_aba_que_mudou', async () => {
    const f = await abrir();
    digitar(f, '#config-grupo_interno_jid', '');
    digitar(f, '#config-alerta_sem_resposta_min', '30');
    await bombear(f);
    expect(salvarCabecalho(f)!.closest('form')!.id).toBe('aba-equipe-form');
    expect(el(f).querySelectorAll('[data-alteracoes-pendentes]').length).toBe(1);
    f.destroy();
  });

  it('CA32_3_habilitado_com_campo_invalido_e_sem_title (Spec 37, D1)', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', '99999');
    await bombear(f);
    const b = salvarCabecalho(f)!;
    expect(b.disabled).toBe(false);
    expect(b.getAttribute('title')).toBeNull();
    b.click();
    enviar(f);
    await bombear(f);
    http.expectNone((r) => r.method === 'PUT');
    // corrigindo, volta a habilitar e o title some
    digitar(f, '#config-carencia_s', '90');
    await bombear(f);
    expect(salvarCabecalho(f)!.disabled).toBe(false);
    expect(salvarCabecalho(f)!.getAttribute('title')).toBeNull();
    f.destroy();
  });

  it('CA32_3_desabilitado_salvando_e_um_put_so_com_clique_duplo', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    salvarCabecalho(f)!.click();
    await bombear(f);
    expect(salvarCabecalho(f)!.disabled).toBe(true);
    salvarCabecalho(f)!.click();
    enviar(f);
    await bombear(f);
    expect(http.match((r) => r.method === 'PUT').length).toBe(1);
    f.destroy();
  });

  it('CA32_3_some_depois_de_salvar', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    salvarCabecalho(f)!.click();
    await bombear(f);
    put().flush(config({ carencia_s: 60 }));
    await bombear(f);
    expect(salvarCabecalho(f)).toBeNull();
    expect(tag(f)).toBeNull();
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 32 CA32.4: confirmar antes de ligar a IA', () => {
  const COM_IA: ModoAtendimento[] = ['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario'];

  for (const de of ['desligado', 'sombra'] as const) {
    for (const para of COM_IA) {
      it(`CA32_4_${de}_para_${para}_pergunta_antes_do_put`, async () => {
        const f = await abrir(config({ modo: de }));
        escolher(f, '#config-modo', para);
        await bombear(f);
        enviar(f);
        await bombear(f);
        http.expectNone((r) => r.method === 'PUT');
        const p = confirmacao.perguntas[0];
        expect(p.titulo).toBe('Ligar a IA neste número?');
        expect(p.confirmar).toBe('Ligar a IA');
        expect(p.cancelar).toBe('Cancelar');
        expect(p.mensagem).toBe(
          `A partir de agora a IA responde aos clientes de Loja 🏪 Centro no modo ${ROTULO_MODO[para]}. ` +
            'As mensagens saem pelo celular do número.',
        );
        confirmacao.responder(true);
        await bombear(f);
        expect(put().request.body).toEqual({ modo: para });
        f.destroy();
      });
    }
  }

  it('CA32_4_cancelar_nao_faz_put_e_mantem_o_modo_escolhido_e_a_alteracao', async () => {
    const f = await abrir();
    digitar(f, '#config-carencia_s', '45'); // outra aba (Limites): fica pendente, não vai no PUT do modo
    escolher(f, '#config-modo', 'ia_primeiro');
    await bombear(f);
    enviar(f);
    await bombear(f);
    confirmacao.responder(false);
    await bombear(f);
    http.expectNone((r) => r.method === 'PUT');
    expect(el(f).querySelector<HTMLSelectElement>('#config-modo')!.value).toBe('ia_primeiro');
    expect(el(f).querySelector<HTMLInputElement>('#config-carencia_s')!.value).toBe('45');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    // o botão não ficou preso em "salvando": dá para tentar de novo
    const salvarDoModo = el(f).querySelector('#config-modo')!.closest('form')!.querySelector<HTMLButtonElement>('button[type=submit]')!;
    expect(salvarDoModo.disabled).toBe(false);
    enviar(f);
    await bombear(f);
    expect(confirmacao.perguntas.length).toBe(2);
    confirmacao.responder(true);
    await bombear(f);
    expect(put().request.body).toEqual({ modo: 'ia_primeiro' });
    f.destroy();
  });

  it('CA32_4_pelo_salvar_do_cabecalho_tambem_pergunta', async () => {
    const f = await abrir();
    escolher(f, '#config-modo', 'humano_primeiro');
    await bombear(f);
    salvarCabecalho(f)!.click();
    await bombear(f);
    expect(confirmacao.perguntas.length).toBe(1);
    http.expectNone((r) => r.method === 'PUT');
    f.destroy();
  });

  for (const [de, para] of [
    ['ia_primeiro', 'humano_primeiro'],
    ['humano_primeiro', 'so_fora_do_horario'],
    ['so_fora_do_horario', 'ia_primeiro'],
    ['ia_primeiro', 'desligado'],
    ['ia_primeiro', 'sombra'],
    ['desligado', 'sombra'],
    ['sombra', 'desligado'],
  ] as const) {
    it(`CA32_4_${de}_para_${para}_salva_sem_perguntar`, async () => {
      const f = await abrir(config({ modo: de }));
      escolher(f, '#config-modo', para);
      await bombear(f);
      enviar(f);
      await bombear(f);
      expect(confirmacao.perguntar).not.toHaveBeenCalled();
      expect(put().request.body).toEqual({ modo: para });
      f.destroy();
    });
  }

  it('CA32_4_alterar_outro_campo_com_modo_com_ia_ja_ligado_nao_pergunta', async () => {
    const f = await abrir(config({ modo: 'ia_primeiro' }));
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    enviar(f);
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    put().flush(config({ modo: 'ia_primeiro', carencia_s: 60 }));
    f.destroy();
  });

  it('CA32_4_depois_de_ligar_a_IA_o_proximo_salvar_ja_parte_do_modo_novo_sem_perguntar', async () => {
    const f = await abrir();
    escolher(f, '#config-modo', 'ia_primeiro');
    await bombear(f);
    enviar(f);
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    put().flush(config({ modo: 'ia_primeiro' }));
    await bombear(f);
    digitar(f, '#config-carencia_s', '60');
    await bombear(f);
    enviar(f);
    await bombear(f);
    expect(confirmacao.perguntas.length).toBe(1);
    put().flush(config({ modo: 'ia_primeiro', carencia_s: 60 }));
    f.destroy();
  });

  it('CA32_4_numero_de_comandos_muda_modo_e_papel_salva_direto_sem_dialogo', async () => {
    const f = await abrir(config({ modo: 'desligado', papel: 'atendimento', comandos_autorizados: [] }));
    escolher(f, '#config-modo', 'ia_primeiro');
    await bombear(f);
    escolher(f, '#config-papel', 'comandos');
    await bombear(f);
    enviar(f);
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    expect(put().request.body).toEqual({ papel: 'comandos' });
    f.destroy();
  });

  it('CA32_4_dialogo_respondido_depois_de_trocar_de_numero_nao_salva_no_numero_novo', async () => {
    const f = await abrir();
    escolher(f, '#config-modo', 'ia_primeiro');
    await bombear(f);
    enviar(f);
    await bombear(f);
    f.componentRef.setInput('numeroId', 2);
    await bombear(f);
    responderCarga(2, config({ numero_id: 2 }));
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectNone((r) => r.method === 'PUT');
    f.destroy();
  });

  it('CA32_4_so_leitura_nao_pergunta_nem_salva', async () => {
    TestBed.inject(EuService).eu.set(soVer());
    const f = await abrir();
    enviar(f);
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    http.expectNone((r) => r.method === 'PUT');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 32 CA32.5: bloquear confirma na configuração', () => {
  it('CA32_5_bloquear_pergunta_com_titulo_mensagem_e_botao_antes_do_post', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '5542999990000');
    await bombear(f);
    enviarBloqueio(f);
    await bombear(f);
    http.expectNone((r) => r.method === 'POST');
    const p = confirmacao.perguntas[0];
    expect(p.titulo).toBe('Bloquear contato');
    expect(p.confirmar).toBe('Bloquear');
    expect(p.mensagem).toContain('99999-0000');
    expect(p.mensagem).toContain(
      'fica silenciado em Loja 🏪 Centro: a IA nunca vai atender este contato neste número. ' +
        'As mensagens continuam registradas.',
    );
    confirmacao.responder(true);
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/1/bloqueios`);
    expect(r.request.body).toEqual({ jid: '5542999990000', motivo: null });
    r.flush({ numero_id: 1, jid: '5542999990000@s.whatsapp.net', motivo: null, criado_em: '2026-10-16T10:00:00' });
    f.destroy();
  });

  it('CA32_5_cancelar_nao_bloqueia_e_mantem_o_texto_dos_campos', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '5542999990000');
    digitar(f, '#bloqueio-motivo', 'colega 👷');
    await bombear(f);
    enviarBloqueio(f);
    await bombear(f);
    confirmacao.responder(false);
    await bombear(f);
    http.expectNone((r) => r.method === 'POST');
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-jid')!.value).toBe('(42) 99999-0000'); // U5, lote 7 (U20c): o campo tem a máscara do telefone
    expect(el(f).querySelector<HTMLInputElement>('#bloqueio-motivo')!.value).toBe('colega 👷');
    // o botão não ficou preso
    enviarBloqueio(f);
    await bombear(f);
    expect(confirmacao.perguntas.length).toBe(2);
    f.destroy();
  });

  it('CA32_5_jid_invalido_nem_pergunta', async () => {
    const f = await abrir();
    digitar(f, '#bloqueio-jid', 'abc');
    await bombear(f);
    enviarBloqueio(f);
    await bombear(f);
    expect(confirmacao.perguntar).not.toHaveBeenCalled();
    f.destroy();
  });

  it('CA32_5_bloquear_nao_conta_como_alteracao_da_configuracao', async () => {
    const f = await abrir();
    colar(f, '#bloqueio-jid', '5542999990000');
    await bombear(f);
    enviarBloqueio(f);
    await bombear(f);
    confirmacao.responder(true);
    await bombear(f);
    http.expectOne((x) => x.method === 'POST').flush({
      numero_id: 1,
      jid: '5542999990000@s.whatsapp.net',
      motivo: null,
      criado_em: '2026-10-16T10:00:00',
    });
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    f.destroy();
  });
});
