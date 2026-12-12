// Spec X, lote 3 (X10 a X13): o estado da IA com a mesma frase em todas as telas, o acompanhado com data de término, a retomada em leitura, a passagem que é só da IA, os
// cartões novos dos Indicadores, a Agenda com "Fechado" e o Salvar do Configurar. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { MotivoIa, Numero } from '../core/api';
import { textoDoMotivo } from '../numeros/numero/motivo-ia';
import { TEXTO_DAS_ETAPAS } from './etapas-da-ativacao';
import { estabilizar, texto } from '../test/spec40';
import { TEXTOS } from '../shared/ajuda/textos';
import { GradeDaSemana } from './agenda/grade-da-semana';
import { ConfigurarPage } from './configurar.page';
import { AtendimentoDoCliente, RetomadaDoCliente } from './configurar.service';
import { agoraNoFuso, linhaDoAcompanhado, linhasDaRetomada } from './estado-da-ia';
import { IndicadoresDoClientePage } from './indicadores/indicadores-do-cliente.page';
import { IndicadoresDoCliente } from './indicadores/indicadores-do-cliente.service';
import { InicioPage } from './inicio.page';
import { InicioDoCliente } from './inicio.service';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ROTULO_DO_COMO_RESPONDE, ROTULO_IA_ACOMPANHADA, ROTULO_IA_PAUSADA_NO_NUMERO, seloDaConversa } from './rotulos-do-cliente';

@Component({ template: '' })
class Vazio {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-x3-1',
  apelido: 'Recepção',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: true,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const FRASES: Partial<Record<MotivoIa, string>> = {
  desligado: 'Não: a IA está pausada',
  sombra: 'Não: a IA sugere, a equipe acompanha',
  ia_primeiro: 'Sim: IA primeiro',
};

function painel(motivo: MotivoIa, extra: Partial<PainelDoCliente> = {}): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu: ['inicio', 'configurar', 'whatsapp', 'relatorios', 'indicadores'],
    primeiros_passos: [{ passo: 'instrucoes', feito: true }],
    ia_por_numero: [
      {
        numero_id: 7,
        apelido: 'Recepção',
        principal: true,
        conexao: 'conectado',
        com_servicos: true,
        responde: motivo === 'ia_primeiro',
        motivo,
        frase: FRASES[motivo] ?? motivo,
      },
    ],
    ...extra,
  };
}

const CONFIG: AtendimentoDoCliente = {
  como_responde: 'ia_primeiro',
  instrucoes: 'Fale com carinho',
  informacoes: '## Serviços e preços\nLimpeza: R$ 150',
  horario: { seg: [['08:00', '12:00']] },
  fuso: 'America/Sao_Paulo',
  mensagem_ao_passar: 'Já chamo a equipe',
  avisar_sem_resposta_min: 15,
  retomada: null,
};

const RETOMADA = (r: Partial<RetomadaDoCliente> = {}): RetomadaDoCliente => ({
  estado: 'ligada',
  tentativas_dias: [1, 3, 7],
  enviadas_30_dias: 4,
  responderam_30_dias: 2,
  ...r,
});

const INICIO: InicioDoCliente = {
  periodo: { desde: '2026-10-09', ate: '2026-10-15' },
  atendidas: 20,
  fora_do_horario: 7,
  primeira_resposta_mediana_s: 60,
  esperando_agora: 0,
  sem_resposta_agora: 0,
  passadas_para_a_equipe: 0,
  passadas_em_conversas: 0,
  ia_pausada_no_periodo: false,
  anterior: { atendidas: 10, fora_do_horario: 2, primeira_resposta_mediana_s: 90, existe: true },
  retomadas: null,
  proximos_passos: null,
};

let http: HttpTestingController;

function preparar(p: PainelDoCliente): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(p);
}

afterEach(() => localStorage.clear());

async function abrirConfigurar(p: PainelDoCliente, config: AtendimentoDoCliente): Promise<{ el: HTMLElement; fixture: ComponentFixture<ConfigurarPage> }> {
  preparar(p);
  const fixture = TestBed.createComponent(ConfigurarPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush([NUMERO]);
  await estabilizar(fixture, 2);
  http.expectOne('/api/cliente/atendimento/7').flush(config);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

async function abrirInicio(p: PainelDoCliente, inicio: InicioDoCliente) {
  preparar(p);
  const fixture = TestBed.createComponent(InicioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  for (const r of http.match((x) => x.url === '/api/cliente/inicio')) r.flush(inicio);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

function digitar(el: HTMLElement, seletor: string, valor: string): void {
  const campo = el.querySelector(seletor) as HTMLTextAreaElement;
  campo.value = valor;
  campo.dispatchEvent(new Event('input', { bubbles: true }));
}

// Texto visível que o cliente não pode ler: o nome do modo em maiúscula e a palavra "modo"
const PROIBIDO = /\bDesligado\b|\bmodo\b/i;

describe('CAX10.3: uma frase por estado, também no fallback do front', () => {
  it('textoDoMotivo devolve a mesma frase do servidor para cada motivo', () => {
    expect(textoDoMotivo('desligado')).toBe('Não: a IA está pausada');
    expect(textoDoMotivo('sombra')).toBe('Não: a IA sugere, a equipe acompanha');
    expect(textoDoMotivo('humano_primeiro', 180)).toBe('Sim, se a equipe não responder em 3 min');
    expect(textoDoMotivo('humano_primeiro', 90)).toBe('Sim, se a equipe não responder em 90 s');
    for (const m of ['inativo', 'desconectado', 'comandos', 'desligado', 'sombra', 'sem_servicos', 'limite', 'limite_hora', 'dentro_do_horario', 'ia_primeiro', 'humano_primeiro', 'fora_do_horario', 'fora_do_horario_sem_horario'] as MotivoIa[]) {
      expect(textoDoMotivo(m, 120), m).not.toMatch(PROIBIDO);
      expect(textoDoMotivo(m, 120), m).not.toMatch(/colaborador/);
    }
  });
});

describe('CAX10.1, CAX10.2 e CAX10.4: Início, Meu WhatsApp e Configurar dizem o mesmo', () => {
  it('Início: a IA pausada diz "Não: a IA está pausada" e nenhum texto diz "Desligado" nem "modo"', async () => {
    const { el, fixture } = await abrirInicio(painel('desligado'), INICIO);
    expect(texto(el)).not.toMatch(PROIBIDO);
    fixture.destroy();
  });

  it('Configurar: a frase no topo de "Como responde" é a do servidor e a opção se chama "IA pausada"', async () => {
    const { el, fixture } = await abrirConfigurar(painel('desligado'), { ...CONFIG, como_responde: 'desligado' });
    expect(texto(el.querySelector('[data-estado-da-ia]'))).toBe('A IA responde neste número? Não: a IA está pausada');
    expect(texto(el.querySelector('[data-modo="desligado"]'))).toContain('IA pausada');
    expect(ROTULO_DO_COMO_RESPONDE['desligado'].titulo).toBe('IA pausada');
    expect(texto(el.querySelector('[data-passo="como"]'))).not.toMatch(PROIBIDO);
    fixture.destroy();
  });

  it('Configurar com o número acompanhado: a mesma frase do servidor e nenhuma palavra "modo"', async () => {
    const { el, fixture } = await abrirConfigurar(painel('sombra'), { ...CONFIG, como_responde: 'acompanhado', acompanhado_ate: '2999-12-20T10:00:00' });
    expect(texto(el.querySelector('[data-estado-da-ia]'))).toBe('A IA responde neste número? Não: a IA sugere, a equipe acompanha');
    expect(texto(el.querySelector('[data-passo="como"]'))).not.toMatch(PROIBIDO);
    fixture.destroy();
  });

  it('o selo da conversa de um número acompanhado é "A IA sugere, a equipe acompanha", nunca "IA pausada neste número"', () => {
    const base = { estado: 'ia' as const, aguardando_humano_desde: null, ia_desligada: false };
    expect(seloDaConversa(base, { responde: false, motivo: 'sombra' }).rotulo).toBe(ROTULO_IA_ACOMPANHADA);
    expect(ROTULO_IA_ACOMPANHADA).toBe('A IA sugere, a equipe acompanha');
    expect(seloDaConversa(base, { responde: false, motivo: 'desligado' }).rotulo).toBe(ROTULO_IA_PAUSADA_NO_NUMERO);
  });

  it('a etapa 5 da ativação diz "A IA sugere, a equipe acompanha" e nenhuma etapa fala em modo', () => {
    expect(TEXTO_DAS_ETAPAS.primeira_semana_acompanhada.apoio).toBe('A IA sugere, a equipe acompanha');
    for (const e of Object.values(TEXTO_DAS_ETAPAS)) {
      expect(`${e.titulo} ${e.tituloFeito} ${e.apoio ?? ''}`).not.toMatch(PROIBIDO);
    }
  });
});

describe('CAX11.2 e CAX11.3: a linha do acompanhado', () => {
  const AGORA = new Date('2026-12-08T13:00:00Z');

  it('com a data no futuro: "Primeira semana: ... Termina em dd/mm ou quando você pedir." e nenhuma promessa de aprovação', () => {
    const linha = linhaDoAcompanhado('2026-12-15T10:00:00', 'America/Sao_Paulo', AGORA);
    expect(linha).toBe('Primeira semana: a IA sugere as respostas e a equipe do Deu Retorno acompanha. Termina em 15/12 ou quando você pedir.');
    expect(linha).not.toMatch(/aprov/i);
  });

  it('vencida ou sem data: "Termina quando a equipe concluir o acompanhamento."', () => {
    expect(linhaDoAcompanhado('2026-12-01T10:00:00', 'America/Sao_Paulo', AGORA)).toContain('Termina quando a equipe concluir o acompanhamento.');
    expect(linhaDoAcompanhado(null, 'America/Sao_Paulo', AGORA)).toContain('Termina quando a equipe concluir o acompanhamento.');
    expect(linhaDoAcompanhado('2026-12-01T10:00:00', 'America/Sao_Paulo', AGORA)).not.toContain('01/12');
  });

  it('o instante de agora no fuso do número', () => {
    expect(agoraNoFuso('America/Sao_Paulo', AGORA)).toBe('2026-12-08T10:00:00');
    expect(agoraNoFuso('America/Manaus', AGORA)).toBe('2026-12-08T09:00:00');
  });

  it('Configurar mostra a data futura e a vencida', async () => {
    const futuro = await abrirConfigurar(painel('sombra'), { ...CONFIG, como_responde: 'acompanhado', acompanhado_ate: '2999-12-20T10:00:00' });
    expect(texto(futuro.el.querySelector('[data-acompanhado]'))).toBe(
      'Primeira semana: a IA sugere as respostas e a equipe do Deu Retorno acompanha. Termina em 20/12 ou quando você pedir.',
    );
    futuro.fixture.destroy();
    TestBed.resetTestingModule();
    const vencido = await abrirConfigurar(painel('sombra'), { ...CONFIG, como_responde: 'acompanhado', acompanhado_ate: '2020-01-02T10:00:00' });
    expect(texto(vencido.el.querySelector('[data-acompanhado]'))).toContain('Termina quando a equipe concluir o acompanhamento.');
    expect(texto(vencido.el.querySelector('[data-acompanhado]'))).not.toContain('02/01');
    vencido.fixture.destroy();
  });
});

describe('CAX11.5 e CAX11.6: a aba Retomada, só leitura', () => {
  it('textos dos estados', () => {
    expect(linhasDaRetomada(RETOMADA())).toEqual([
      'Ligada',
      '1, 3 e 7 dias depois da última mensagem',
      'Nos últimos 30 dias, em todos os seus números: 4 clientes receberam, 2 responderam',
      'Para mudar, fale com a gente.',
    ]);
    expect(linhasDaRetomada(RETOMADA({ estado: 'desligada' }))).toEqual(['Desligada', 'Para mudar, fale com a gente.']);
    expect(linhasDaRetomada(RETOMADA({ estado: 'pausada' }))[0]).toBe('Pausada por segurança; a equipe já está vendo');
  });

  it('a aba mostra o estado, as tentativas e os números, sem campo editável nem Salvar', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro'), { ...CONFIG, retomada: RETOMADA() });
    const aba = el.querySelector('[data-etapa="retomada"]') as HTMLElement;
    expect(aba).not.toBeNull();
    aba.click();
    await estabilizar(fixture);
    const passo = el.querySelector('[data-passo="retomada"]') as HTMLElement;
    const t = texto(passo);
    expect(t).toContain('Ligada');
    expect(t).toContain('1, 3 e 7 dias depois da última mensagem');
    expect(t).toContain('4 clientes receberam, 2 responderam');
    expect(t).toContain('Para mudar, fale com a gente.');
    expect(passo.querySelector('input, textarea, select, button')).toBeNull();
    expect(el.querySelector('[data-salvar]')).toBeNull();
    fixture.destroy();
  });

  it('com a função desligada (retomada nula) a aba não aparece', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro'), { ...CONFIG, retomada: null });
    expect(el.querySelector('[data-etapa="retomada"]')).toBeNull();
    fixture.destroy();
  });
});

describe('CAX12.2: o cartão de passadas com a IA pausada', () => {
  it('mostra 0 e "A IA esteve pausada neste período" quando o servidor prova a pausa', async () => {
    const { el, fixture } = await abrirInicio(painel('desligado'), { ...INICIO, passadas_para_a_equipe: 0, ia_pausada_no_periodo: true });
    const cartao = el.querySelector('[data-cartao="passadas"]') as HTMLElement;
    expect(texto(cartao.querySelector('.otz-kpi__valor'))).toBe('0');
    expect(texto(cartao.querySelector('[data-passagens]'))).toBe('A IA esteve pausada neste período');
    fixture.destroy();
  });

  it('sem a prova, mostra os números normais', async () => {
    const { el, fixture } = await abrirInicio(painel('ia_primeiro'), { ...INICIO, passadas_para_a_equipe: 3, passadas_em_conversas: 2, ia_pausada_no_periodo: false });
    const cartao = el.querySelector('[data-cartao="passadas"]') as HTMLElement;
    expect(texto(cartao.querySelector('.otz-kpi__valor'))).toBe('3');
    expect(texto(cartao.querySelector('[data-passagens]'))).not.toContain('pausada');
    fixture.destroy();
  });
});

describe('CAX12.4: como os números são contados', () => {
  it('a frase da passagem está no catálogo', () => {
    const frases = (TEXTOS['indicadores.comoFunciona'] as { frases: (string | (() => string))[] }).frases.map((f) => (typeof f === 'function' ? f() : f));
    expect(frases).toContain('Passagem para a equipe é só quando a IA ou o sistema passa a conversa; a equipe assumir ou escrever por conta própria não conta.');
  });
});

describe('CAX13.1 e CAX13.3: o destaque e o link do Início', () => {
  it('o destaque tem o título "Atendidas fora do horário" acima do número', async () => {
    const { el, fixture } = await abrirInicio(painel('ia_primeiro'), INICIO);
    const destaque = el.querySelector('[data-destaque]') as HTMLElement;
    const titulo = destaque.querySelector('[data-destaque-titulo]') as HTMLElement;
    expect(texto(titulo)).toBe('Atendidas fora do horário');
    const numero = destaque.querySelector('.cliente-destaque__numero') as HTMLElement;
    expect(titulo.compareDocumentPosition(numero) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    fixture.destroy();
  });

  it('o link "Ver o relatório do mês" aparece com relatórios no menu e some sem ele', async () => {
    const com = await abrirInicio(painel('ia_primeiro'), INICIO);
    expect(texto(com.el.querySelector('[data-ver-relatorio]'))).toBe('Ver o relatório do mês');
    com.fixture.destroy();
    TestBed.resetTestingModule();
    const sem = await abrirInicio(painel('ia_primeiro', { menu: ['inicio', 'indicadores'] }), INICIO);
    expect(sem.el.querySelector('[data-ver-relatorio]')).toBeNull();
    sem.fixture.destroy();
  });
});

describe('CAX13.2: os cartões novos dos Indicadores', () => {
  const mapa = Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0));
  const DADOS: IndicadoresDoCliente = {
    periodo: { desde: '2026-10-09', ate: '2026-10-15', dias: 7 },
    numero_id: null,
    numeros: [{ numero_id: 7, apelido: 'Recepção' }],
    conversas_atendidas: 5,
    mapa_hora: mapa,
    por_dia: [],
    resolvidas_pela_ia: { ligada: true, conversas: 3, resolvidas: 1, taxa: 0.3333 },
    transferencias: { total: 0, conversas: 0, por_motivo: [], assumidas_pela_equipe: { total: 23, conversas: 23 } },
    espera_apos_transferencia: { mediana_s: null, amostras: 0 },
    retomadas: { enviadas: 4, responderam: 2 },
    avaliacoes: { marcados: 2, pre_agendados: 1 },
  };

  async function abrir(dados: IndicadoresDoCliente) {
    preparar(painel('ia_primeiro', { responsavel: false }));
    const fixture = TestBed.createComponent(IndicadoresDoClientePage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.url === '/api/cliente/indicadores').flush(dados);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('mostra "Voltaram depois da retomada" e "Avaliações marcadas" com os números do período', async () => {
    const { el, fixture } = await abrir(DADOS);
    expect(texto(el.querySelector('[data-cartao="retomadas"]'))).toContain('Voltaram depois da retomada');
    expect(texto(el.querySelector('[data-cartao="retomadas"]'))).toContain('2 de 4');
    expect(texto(el.querySelector('[data-cartao="avaliacoes"]'))).toContain('Avaliações marcadas');
    expect(texto(el.querySelector('[data-cartao="avaliacoes"]'))).toContain('3');
    expect(texto(el.querySelector('[data-cartao="passadas"]'))).toContain('0');
    fixture.destroy();
  });

  it('com o bloco nulo (função desligada ou número escolhido) o cartão não aparece', async () => {
    const { el, fixture } = await abrir({ ...DADOS, retomadas: null, avaliacoes: null });
    expect(el.querySelector('[data-cartao="retomadas"]')).toBeNull();
    expect(el.querySelector('[data-cartao="avaliacoes"]')).toBeNull();
    fixture.destroy();
  });
});

describe('CAX13.6: o Salvar do Configurar', () => {
  it('desabilitado sem alteração, habilita ao mudar um campo', async () => {
    const { el, fixture } = await abrirConfigurar(painel('ia_primeiro'), CONFIG);
    (el.querySelector('[data-etapa="mensagens"]') as HTMLElement).click();
    await estabilizar(fixture);
    const salvar = el.querySelector('[data-salvar]') as HTMLButtonElement;
    expect(salvar.disabled).toBe(true);
    digitar(el, '#cfg-passar', 'Outra mensagem');
    await estabilizar(fixture);
    expect((el.querySelector('[data-salvar]') as HTMLButtonElement).disabled).toBe(false);
    fixture.destroy();
  });

  it('no "Ver como" em modo ver, Salvar e Copiar ficam desabilitados com a dica', async () => {
    const outro: Numero = { ...NUMERO, id: 8, apelido: 'Vendas', principal: false };
    preparar(painel('ia_primeiro', { ver_como: { modo: 'ver' } }));
    const fixture = TestBed.createComponent(ConfigurarPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([NUMERO, outro]);
    await estabilizar(fixture, 2);
    http.expectOne('/api/cliente/atendimento/7').flush(CONFIG);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('[data-etapa="mensagens"]') as HTMLElement).click();
    await estabilizar(fixture);
    digitar(el, '#cfg-passar', 'Outra mensagem');
    await estabilizar(fixture);
    expect((el.querySelector('[data-salvar]') as HTMLButtonElement).disabled).toBe(true);
    expect((el.querySelector('[data-copiar-abrir]') as HTMLButtonElement).disabled).toBe(true);
    expect(texto(el.querySelector('[data-so-leitura]'))).toBe('Só leitura: passe a editar para salvar.');
    expect(texto(el.querySelector('[data-so-leitura-salvar]'))).toBe('Só leitura: passe a editar para salvar.');
    fixture.destroy();
  });

  it('no modo guiado em "Ver como" modo ver, o Salvar do último passo mostra a dica como texto visível', async () => {
    preparar(painel('ia_primeiro', { ver_como: { modo: 'ver' }, primeiros_passos: [{ passo: 'instrucoes', feito: false }] }));
    const fixture = TestBed.createComponent(ConfigurarPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([NUMERO]);
    await estabilizar(fixture, 2);
    http.expectOne('/api/cliente/atendimento/7').flush(CONFIG);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    for (let i = 0; i < 3; i++) {
      (el.querySelector('[data-continuar]') as HTMLElement).click();
      await estabilizar(fixture);
    }
    expect((el.querySelector('[data-salvar]') as HTMLButtonElement).disabled).toBe(true);
    expect(texto(el.querySelector('[data-so-leitura-salvar]'))).toBe('Só leitura: passe a editar para salvar.');
    fixture.destroy();
  });
});

describe('CAX13.5: a visão Semana da Agenda', () => {
  const EXPEDIENTE = Object.fromEntries(['seg', 'ter', 'qua', 'qui', 'sex', 'sab'].map((d) => [d, [['06:00', '17:00']]])) as never;

  async function abrirSemana(expediente: unknown) {
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }])] });
    const fixture = TestBed.createComponent(GradeDaSemana);
    fixture.componentRef.setInput('calendario', {
      agenda: { fuso: 'America/Sao_Paulo', ativa: true, modo_ia: 'sem_uso', passo_min: 30, expediente },
      recursos: [{ id: 1, tipo: 'profissional', nome: 'Ana', ordem: 1, expediente: null }],
      servicos: [],
      pode_configurar: true,
      pode_avisar_contato: true,
      pode_abrir_conversa: true,
      hoje: '2026-12-08',
    });
    fixture.componentRef.setInput('inicio', '2026-12-07');
    fixture.componentRef.setInput('recursoId', 1);
    fixture.componentRef.setInput('compromissos', []);
    fixture.componentRef.setInput('bloqueios', []);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('expediente de segunda a sábado: a grade vai de 06 a 17 e só o domingo é "Fechado"', async () => {
    const { el, fixture } = await abrirSemana(EXPEDIENTE);
    const horas = Array.from(el.querySelectorAll('.cal-horas__hora')).map((h) => texto(h));
    expect(horas[0]).toBe('06:00');
    expect(horas[horas.length - 1]).toBe('16:00');
    const fechados = Array.from(el.querySelectorAll('[data-titulo]')).filter((t) => t.querySelector('[data-fechado]')).map((t) => t.getAttribute('data-titulo'));
    expect(fechados).toEqual(['d2026-12-13']);
    fixture.destroy();
  });

  it('agenda sem expediente: 07 a 20 e todos os dias "Fechado"', async () => {
    const { el, fixture } = await abrirSemana({});
    const horas = Array.from(el.querySelectorAll('.cal-horas__hora')).map((h) => texto(h));
    expect(horas[0]).toBe('07:00');
    expect(horas[horas.length - 1]).toBe('19:00');
    expect(el.querySelectorAll('[data-fechado]').length).toBe(7);
    fixture.destroy();
  });
});
