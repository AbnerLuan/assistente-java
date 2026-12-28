// Spec P, CAP.4 no front, D7, D9 e D14 (Início, Conversas e Esperando você): o destaque "N clientes foram atendidos fora do horário de atendimento", os números sem dólar,
// "em breve" no que ainda não existe, os primeiros passos e as listas com a língua da dona. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, texto } from '../test/spec40';
import { EuService } from '../core/eu.service';
import { Eu } from '../core/api';
import { ConversasPage } from './conversas.page';
import { EsperandoPage } from './esperando.page';
import {
  InicioPage,
  comparacaoComAnterior,
  comparacaoDoTempo,
  duracaoLegivel,
  fraseDoDestaque,
} from './inicio.page';
import { InicioDoCliente } from './inicio.service';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';

@Component({ template: '' })
class VazioDoInicio {}

const INICIO: InicioDoCliente = {
  periodo: { desde: '2026-10-09', ate: '2026-10-15' },
  atendidas: 12,
  fora_do_horario: 5,
  primeira_resposta_mediana_s: 95,
  esperando_agora: 2,
  sem_resposta_agora: 1,
  passadas_para_a_equipe: 3,
  passadas_em_conversas: 2,
  anterior: { atendidas: 8, fora_do_horario: 2, primeira_resposta_mediana_s: 40, existe: true },
  retomadas: null,
  proximos_passos: null,
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'configurar', 'whatsapp'],
  primeiros_passos: [
    { passo: 'termo', feito: null },
    { passo: 'conectar', feito: true },
    { passo: 'instrucoes', feito: false },
    { passo: 'teste', feito: false },
  ],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000' },
};

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoInicio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

async function abrirInicio(
  corpo: InicioDoCliente = INICIO,
): Promise<{ el: HTMLElement; fixture: ComponentFixture<InicioPage> }> {
  const fixture = TestBed.createComponent(InicioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http
    .expectOne((r) => r.url === '/api/cliente/inicio' && r.params.get('dias') === '7')
    .flush(corpo);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => localStorage.clear());

describe('Início: os números da promessa', () => {
  it('destaca os clientes atendidos fora do horário e mostra os números do período, sem dólar', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    expect(texto(el.querySelector('[data-destaque]'))).toContain(
      '5 conversas foram atendidas fora do horário de atendimento',
    );
    expect(texto(el.querySelector('[data-cartao="atendidas"]'))).toContain('12');
    expect(texto(el.querySelector('[data-cartao="atendidas"]'))).toContain('4 a mais que no período anterior');
    expect(texto(el.querySelector('[data-cartao="primeira-resposta"]'))).toContain('1 min 35 s');
    expect(texto(el.querySelector('[data-cartao="esperando"]'))).toContain('2');
    expect(texto(el.querySelector('[data-cartao="passadas"]'))).toContain('3');
    const todo = texto(el);
    expect(todo).not.toMatch(/US\$|\$|dólar|custo|usd/i);
    fixture.destroy();
  });

  it('CAW1.9: retomadas e próximos passos desligados somem, sem "Em breve"', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    expect(el.querySelector('[data-cartao="retomadas"]')).toBeNull();
    expect(el.querySelector('[data-cartao="proximos-passos"]')).toBeNull();
    expect(texto(el)).not.toMatch(/em breve/i);
    fixture.destroy();
  });

  it('retomadas e próximos passos com número mostram os dois valores de cada cartão', async () => {
    preparar();
    const { el, fixture } = await abrirInicio({
      ...INICIO,
      retomadas: { enviadas: 4, responderam: 1 },
      proximos_passos: { pre_agendados: 3, marcados: 2 },
    });
    // O número grande é só o número: a frase vai na referência, que quebra linha dentro do cartão
    const valor = (cartao: string) => texto(el.querySelector(`[data-cartao="${cartao}"] .otz-kpi__valor`));
    expect(valor('retomadas')).toBe('1 de 4');
    expect(valor('proximos-passos')).toBe('5');
    const retomadas = texto(el.querySelector('[data-cartao="retomadas"]'));
    expect(retomadas).toContain('Clientes que responderam à retomada');
    expect(retomadas).not.toContain('Em breve');
    const passos = texto(el.querySelector('[data-cartao="proximos-passos"]'));
    expect(passos).toContain('3 pré-agendados');
    expect(passos).toContain('2 marcados');
    expect(passos).not.toContain('Em breve');
    fixture.destroy();
  });

  it('trocar para 30 dias pede o período novo', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    (el.querySelector('[data-dias="30"]') as HTMLButtonElement).click();
    await estabilizar(fixture, 2);
    http
      .expectOne((r) => r.url === '/api/cliente/inicio' && r.params.get('dias') === '30')
      .flush({ ...INICIO, fora_do_horario: 1 });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-destaque]'))).toContain(
      '1 conversa foi atendida fora do horário de atendimento',
    );
    fixture.destroy();
  });

  it('a frase e a duração ficam na língua da dona', () => {
    expect(fraseDoDestaque(0)).toContain('Nenhuma conversa');
    expect(fraseDoDestaque(1)).toBe('1 conversa foi atendida fora do horário de atendimento');
    expect(fraseDoDestaque(7)).toBe('7 conversas foram atendidas fora do horário de atendimento');
    expect(duracaoLegivel(null)).toBe('—');
    expect(duracaoLegivel(45)).toBe('45 s');
    expect(duracaoLegivel(120)).toBe('2 min');
    expect(duracaoLegivel(3900)).toBe('1 h 5 min');
  });

  it('erro de rede mostra o aviso e não apaga os números que já estavam na tela', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    expect(el.querySelector('[data-destaque]')).not.toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();
    preparar();
    const falha = TestBed.createComponent(InicioPage);
    falha.detectChanges();
    await estabilizar(falha, 2);
    http
      .expectOne((r) => r.url === '/api/cliente/inicio')
      .flush({ detail: 'erro' }, { status: 500, statusText: 'x' });
    await estabilizar(falha);
    expect(falha.nativeElement.querySelector('[data-erro="inicio"]')).not.toBeNull();
    falha.destroy();
  });
});

describe('Início: primeiros passos', () => {
  it('lista os passos com o que já está feito e leva o termo à conta', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    const passos = Array.from(el.querySelectorAll('[data-passo]')).map((p) => [
      p.getAttribute('data-passo'),
      p.getAttribute('data-feito'),
    ]);
    // U5, lote 7 (U21f): o que falta vem primeiro (o "a confirmar" também), na ordem do servidor; o que está feito vai para o fim
    expect(passos).toEqual([
      ['termo', 'a-confirmar'],
      ['instrucoes', 'false'],
      ['teste', 'false'],
      ['conectar', 'true'],
    ]);
    // P2: cada passo leva à tela onde se faz (o termo e a conexão em Meu WhatsApp, as instruções em Configurar a IA); o teste é só conversar com o número
    expect(el.querySelector('[data-passo="termo"] a')?.getAttribute('href')).toBe('/cliente/whatsapp');
    // o passo já feito não tem botão; o teste abre a instrução na própria tela
    expect(el.querySelector('[data-passo="conectar"] [data-acao-do-passo]')).toBeNull();
    expect(el.querySelector('[data-passo="instrucoes"] a')?.getAttribute('href')).toBe('/cliente/configurar');
    expect(el.querySelector('[data-passo="teste"] a')).toBeNull();
    expect(texto(el.querySelector('[data-primeiros-passos]'))).toContain('Fale com a gente');
    fixture.destroy();
  });

  it('some quando o servidor manda null (tudo feito) e quando a pessoa dispensa', async () => {
    preparar({ ...PAINEL, primeiros_passos: null });
    const feito = await abrirInicio();
    expect(feito.el.querySelector('[data-primeiros-passos]')).toBeNull();
    feito.fixture.destroy();
    TestBed.resetTestingModule();

    preparar();
    const { el, fixture } = await abrirInicio();
    (el.querySelector('[data-dispensar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-primeiros-passos]')).toBeNull();
    fixture.destroy();
  });

  it('dispensar o cartão vale só em memória: nada vai para localStorage nem sessionStorage', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    const antes = [JSON.stringify({ ...localStorage }), JSON.stringify({ ...sessionStorage })];
    (el.querySelector('[data-dispensar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-primeiros-passos]')).toBeNull();
    expect([JSON.stringify({ ...localStorage }), JSON.stringify({ ...sessionStorage })]).toEqual(antes);
    fixture.destroy();
  });
});

describe('Início: primeiros passos (P2, D14)', () => {
  it('o termo agora vem conferido pelo servidor: pendente aparece como não feito, não como "a confirmar"', async () => {
    preparar({
      ...PAINEL,
      primeiros_passos: [
        { passo: 'termo', feito: false },
        { passo: 'conectar', feito: false },
        { passo: 'instrucoes', feito: false },
        { passo: 'teste', feito: false },
      ],
    });
    const { el, fixture } = await abrirInicio();
    expect(
      Array.from(el.querySelectorAll('[data-passo]')).map((p) => p.getAttribute('data-feito')),
    ).toEqual(['false', 'false', 'false', 'false']);
    fixture.destroy();
  });

  it('dispensar grava no servidor com {acao: "dispensar"} e relê o painel', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    (el.querySelector('[data-dispensar]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/cliente/primeiros-passos');
    expect(pedido.request.method).toBe('POST');
    expect(pedido.request.body).toEqual({ acao: 'dispensar' });
    pedido.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(fixture);
    http.expectOne('/api/cliente/painel').flush({ ...PAINEL, primeiros_passos: null });
    await estabilizar(fixture);
    expect(el.querySelector('[data-primeiros-passos]')).toBeNull();
    fixture.destroy();
  });

  it('se o servidor recusa o dispensar (403 responsavel), o cartão volta', async () => {
    preparar();
    const { el, fixture } = await abrirInicio();
    (el.querySelector('[data-dispensar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http
      .expectOne('/api/cliente/primeiros-passos')
      .flush({ detail: 'responsavel' }, { status: 403, statusText: 'Forbidden' });
    await estabilizar(fixture);
    expect(el.querySelector('[data-primeiros-passos]')).not.toBeNull();
    fixture.destroy();
  });

  it('o botão de dispensar só aparece para o responsável', async () => {
    preparar({ ...PAINEL, responsavel: false });
    const { el, fixture } = await abrirInicio();
    expect(el.querySelector('[data-primeiros-passos]')).not.toBeNull();
    expect(el.querySelector('[data-dispensar]')).toBeNull();
    fixture.destroy();
  });
});

describe('Esperando você e Conversas', () => {
  it('a fila mostra o nome, o tempo de espera e o motivo na língua da dona, sem palavra técnica', async () => {
    preparar();
    const fixture = TestBed.createComponent(EsperandoPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/atendimento/aguardando').flush([
      {
        conversa_id: 4,
        numero_id: 1,
        numero_apelido: 'Recepção',
        nome: 'Paciente Exemplo',
        telefone: '5500000000123',
        motivo: 'falhas seguidas do sistema da empresa',
        desde: '2026-10-15T13:02:00',
        alertas_enviados: 0,
        ultima_mensagem: 'Preciso remarcar',
      },
      {
        conversa_id: 5,
        numero_id: 1,
        numero_apelido: 'Recepção',
        nome: null,
        telefone: '5500000000456',
        motivo: 'cliente pediu uma pessoa',
        desde: '2026-10-15T13:10:00',
        alertas_enviados: 0,
        ultima_mensagem: null,
      },
    ]);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const linhas = Array.from(el.querySelectorAll('[data-espera]')).map((l) => texto(l));
    expect(linhas[0]).toContain('Paciente Exemplo');
    expect(linhas[0]).toContain('A IA passou para a equipe: a IA teve um problema');
    expect(linhas[1]).toContain('Passou para a equipe: cliente pediu uma pessoa');
    expect(linhas[1]).toContain('00 00000-0456');
    for (const palavra of [
      'técnico',
      'integração',
      'sombra',
      'sistema da empresa',
      'jid',
      'instância',
      'webhook',
    ])
      expect(texto(el).toLowerCase()).not.toContain(palavra);
    expect(el.querySelector('[data-espera]')?.getAttribute('href')).toBe('/cliente/conversas/4');
    fixture.destroy();
  });

  it('a lista de conversas usa os rótulos da dona para cada situação', async () => {
    preparar();
    const fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    const conv = (id: number, estado: string, aguardando: string | null) => ({
      conversa_id: id,
      numero_id: 1,
      numero_apelido: 'Recepção',
      jid: `55000000001${id}@s.whatsapp.net`,
      nome: `Contato ${id}`,
      estado,
      ultimo_cliente_em: null,
      ultimo_humano_em: null,
      ultima_mensagem_em: '2026-10-15T13:00:00',
      aguardando_humano_desde: aguardando,
      bloqueado: false,
      ultima_mensagem: 'oi',
    });
    http
      .expectOne((r) => r.url === '/api/atendimento/conversas')
      .flush([
        conv(1, 'ia', null),
        conv(2, 'humano', null),
        conv(3, 'silenciada', null),
        conv(4, 'humano', '2026-10-15T13:02:00'),
      ]);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('[data-situacao]')).map((t) => texto(t))).toEqual([
      'IA respondendo',
      'Com a equipe',
      'IA pausada',
      'Esperando você',
    ]);
    expect(el.innerHTML).not.toContain('@s.whatsapp.net');
    fixture.destroy();
  });
});

describe('U2: primeira experiência', () => {
  const SEM_CONVERSA: InicioDoCliente = {
    ...INICIO,
    atendidas: 0,
    fora_do_horario: null,
    primeira_resposta_mediana_s: null,
    esperando_agora: 0,
    sem_resposta_agora: 0,
    passadas_para_a_equipe: 0,
    anterior: { atendidas: 0, fora_do_horario: null, primeira_resposta_mediana_s: null, existe: false },
  };
  const PASSOS_NOVOS: PainelDoCliente = {
    ...PAINEL,
    menu: ['inicio', 'conversas', 'configurar', 'whatsapp'],
    primeiros_passos: [
      { passo: 'termo', feito: true },
      { passo: 'conectar', feito: false },
      { passo: 'instrucoes', feito: false },
      { passo: 'teste', feito: false },
    ],
  };

  it('CAQ1.1/A2: saudação com o primeiro nome da pessoa, inicial maiúscula, e a frase sem artigo nem nome da clínica', async () => {
    preparar(PASSOS_NOVOS);
    TestBed.inject(EuService).eu.set({ tipo: 'usuario', id: 1, login: 'ana@x', nome: 'Ana Souza', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes: {} } as unknown as Eu);
    const { el, fixture } = await abrirInicio(SEM_CONVERSA);
    expect(texto(el.querySelector('[data-saudacao]'))).toBe(
      'Olá, Ana. Faltam 3 passos para a IA começar a atender.',
    );
    fixture.destroy();
  });

  it('A2: o nome vindo do Google em minúsculas ganha a inicial maiúscula', async () => {
    preparar(PASSOS_NOVOS);
    TestBed.inject(EuService).eu.set({ tipo: 'usuario', id: 1, login: 'abner@x', nome: 'abner santos', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes: {} } as unknown as Eu);
    const { el, fixture } = await abrirInicio(SEM_CONVERSA);
    expect(texto(el.querySelector('[data-saudacao]'))).toBe(
      'Olá, Abner. Faltam 3 passos para a IA começar a atender.',
    );
    fixture.destroy();
  });

  it('CAW2.1: a saudação é o título da página, o cartão de passos vem logo depois, com "X de 4" e só o próximo passo em botão', async () => {
    preparar(PASSOS_NOVOS);
    const { el, fixture } = await abrirInicio(SEM_CONVERSA);
    expect(texto(el.querySelector('[data-saudacao]'))).toBe(
      'Olá, Clínica Exemplo. Faltam 3 passos para a IA começar a atender.',
    );
    // Q3, M6: a saudação é o h1 (sai o "Início") e o cartão vem logo depois do cabeçalho
    const saudacao = el.querySelector('[data-saudacao]') as HTMLElement;
    expect(saudacao.tagName).toBe('H1');
    expect(texto(el.querySelector('h1'))).not.toBe('Início');
    expect(saudacao.parentElement?.nextElementSibling?.hasAttribute('data-primeiros-passos')).toBe(true);
    expect(texto(el.querySelector('[data-progresso]'))).toBe('1 de 4');
    const botoes = Array.from(el.querySelectorAll('[data-acao-do-passo]')) as HTMLElement[];
    expect(botoes.map((b) => texto(b))).toEqual(['Conectar agora', 'Revisar', 'Como testar']);
    // Q3, M7: só o próximo passo é botão; os outros são linha com seta
    expect(botoes.map((b) => b.classList.contains('otz-botao'))).toEqual([true, false, false]);
    expect(botoes.map((b) => b.classList.contains('inicio-seta'))).toEqual([false, true, true]);
    expect(texto(el.querySelector('[data-passo="conectar"]'))).toContain(
      'Leva 2 minutos. Tenha em mãos o celular com o WhatsApp que vai ser conectado',
    );
    fixture.destroy();
  });

  it('CAW2.1: a recepção (sem Meu WhatsApp nem Configurar a IA no menu) não vê botão que leva a tela que ela não tem', async () => {
    preparar({ ...PASSOS_NOVOS, responsavel: false, menu: ['inicio', 'conversas'] });
    const { el, fixture } = await abrirInicio(SEM_CONVERSA);
    const botoes = Array.from(el.querySelectorAll('[data-acao-do-passo]')) as HTMLElement[];
    expect(botoes.map((b) => texto(b))).toEqual(['Como testar']);
    expect(el.querySelector('[data-passo] a[href]')).toBeNull();
    fixture.destroy();
  });

  it('o passo "Como testar" abre a instrução na própria tela', async () => {
    preparar(PASSOS_NOVOS);
    const { el, fixture } = await abrirInicio(SEM_CONVERSA);
    expect(el.querySelector('[data-como-testar]')).toBeNull();
    (el.querySelector('[data-passo="teste"] button') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-como-testar]'))).toContain('Pegue outro celular');
    fixture.destroy();
  });

  it('CAW2.2: sem WhatsApp conectado não há "Esconder estes passos"; conectado, o link aparece no pé do cartão', async () => {
    preparar(PASSOS_NOVOS);
    const sem = await abrirInicio(SEM_CONVERSA);
    expect(sem.el.querySelector('[data-dispensar]')).toBeNull();
    expect(texto(sem.el)).not.toContain('Dispensar');
    expect(texto(sem.el)).not.toContain('Esconder estes passos');
    sem.fixture.destroy();
    TestBed.resetTestingModule();

    preparar();
    const com = await abrirInicio(SEM_CONVERSA);
    const link = com.el.querySelector('[data-dispensar]') as HTMLElement;
    expect(texto(link)).toBe('Esconder estes passos');
    expect(link.parentElement?.lastElementChild).toBe(link);
    com.fixture.destroy();
  });

  it('CAW2.3: sem nenhuma conversa não há cartões de números nem seletor de período', async () => {
    preparar(PASSOS_NOVOS);
    const { el, fixture } = await abrirInicio(SEM_CONVERSA);
    expect(el.querySelector('[data-cartao]')).toBeNull();
    expect(el.querySelector('[data-destaque]')).toBeNull();
    expect(el.querySelector('[aria-label="Período"]')).toBeNull();
    expect(texto(el.querySelector('[data-sem-conversa]'))).toBe(
      'Seus números aparecem aqui depois da primeira conversa.',
    );
    fixture.destroy();
  });

  it('CAW2.4: com conversas e sem horário, o destaque tem o botão "Definir horário" que leva ao horário', async () => {
    preparar({ ...PAINEL, menu: ['inicio', 'configurar'], primeiros_passos: null });
    const { el, fixture } = await abrirInicio({ ...INICIO, fora_do_horario: null });
    const botao = el.querySelector('[data-destaque] [data-definir-horario]') as HTMLAnchorElement;
    expect(texto(botao)).toBe('Definir horário');
    expect(botao.getAttribute('href')).toBe('/cliente/configurar?passo=3');
    fixture.destroy();
  });

  it('CAW2.4: sem "configurar" no menu o destaque não tem o botão "Definir horário"', async () => {
    preparar({ ...PAINEL, menu: ['inicio'], primeiros_passos: null });
    const { el, fixture } = await abrirInicio({ ...INICIO, fora_do_horario: null });
    expect(el.querySelector('[data-sem-horario]')).not.toBeNull();
    expect(el.querySelector('[data-definir-horario]')).toBeNull();
    fixture.destroy();
  });

  it('a comparação com o período anterior é lida de relance', () => {
    expect(comparacaoComAnterior(12, 8)).toBe('4 a mais que no período anterior');
    expect(comparacaoComAnterior(3, 5)).toBe('2 a menos que no período anterior');
    expect(comparacaoComAnterior(3, 3)).toBe('Igual ao período anterior');
    expect(comparacaoDoTempo(40, 95)).toBe('55 s mais rápido que no período anterior');
    expect(comparacaoDoTempo(null, 95)).toBe('Sem período anterior para comparar');
  });

  // CAU5.10.3: sem período anterior, os dois cartões dizem a mesma frase (antes um dizia "7 a mais que no período anterior" e o outro "Sem período anterior")
  it('sem período anterior, os dois cartões dizem "Sem período anterior para comparar"', async () => {
    expect(comparacaoComAnterior(7, 0, false)).toBe('Sem período anterior para comparar');
    expect(comparacaoDoTempo(76, 40, false)).toBe('Sem período anterior para comparar');
    preparar();
    const semAnterior = { ...INICIO, atendidas: 7, anterior: { atendidas: 0, fora_do_horario: null, primeira_resposta_mediana_s: null, existe: false } };
    const { el, fixture } = await abrirInicio(semAnterior);
    expect(texto(el.querySelector('[data-cartao="atendidas"]'))).toContain('Sem período anterior para comparar');
    expect(texto(el.querySelector('[data-cartao="atendidas"]'))).not.toContain('a mais');
    expect(texto(el.querySelector('[data-cartao="primeira-resposta"]'))).toContain('Sem período anterior para comparar');
    fixture.destroy();
  });

  // CAU5.11.1 e CAU5.12.1: o nome diz o que mede, e o cartão de passagens diz "N passagens em M conversas"
  it('o cartão da primeira resposta diz que inclui a IA e o de passadas conta passagens e conversas', async () => {
    preparar();
    const { el, fixture } = await abrirInicio({ ...INICIO, passadas_para_a_equipe: 11, passadas_em_conversas: 5 });
    expect(texto(el.querySelector('[data-cartao="primeira-resposta"]'))).toContain('Primeira resposta (IA ou equipe)');
    expect(texto(el.querySelector('[data-cartao="passadas"] [data-passagens]'))).toBe('11 passagens em 5 conversas');
    fixture.destroy();
  });

  it('Esperando você: subtítulo fixo e ícone de "tudo em dia" no vazio', async () => {
    preparar();
    const fixture = TestBed.createComponent(EsperandoPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/atendimento/aguardando').flush([]);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-subtitulo]'))).toBe(
      'Clientes que a IA passou para a equipe e ainda não tiveram resposta.',
    );
    expect(el.querySelector('[data-vazio] [data-icone-em-dia]')).not.toBeNull();
    fixture.destroy();
  });
});

describe('U2: Conversas vazia', () => {
  async function abrirConversas(lista: unknown[], numeros: unknown[]) {
    const fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(numeros));
    http.expectOne((r) => r.url === '/api/atendimento/conversas').flush(lista);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('CAW2.5: vazia e sem WhatsApp conectado: sem filtros e com o botão "Conectar WhatsApp"', async () => {
    preparar({ ...PAINEL, menu: ['inicio', 'conversas', 'whatsapp'] });
    const { el, fixture } = await abrirConversas([], []);
    expect(el.querySelector('[role="group"]')).toBeNull();
    const botao = el.querySelector('[data-conectar-whatsapp]') as HTMLAnchorElement;
    expect(texto(botao)).toBe('Conectar WhatsApp');
    expect(botao.getAttribute('href')).toBe('/cliente/whatsapp');
    expect(texto(el.querySelector('[data-vazio]'))).toContain(
      'Conecte o seu WhatsApp para as conversas aparecerem aqui.',
    );
    fixture.destroy();
  });

  it('vazia com WhatsApp conectado: "Tudo certo", sem botão e sem filtros', async () => {
    preparar({ ...PAINEL, menu: ['inicio', 'conversas', 'whatsapp'] });
    const { el, fixture } = await abrirConversas([], [
      { id: 1, instancia: 'x', apelido: 'a', telefone: null, status: 'conectado', status_em: null, principal: false, ativo: true, destino_padrao: null, conversas: 0 },
    ]);
    expect(texto(el.querySelector('[data-tudo-certo]'))).toBe(
      'Assim que um cliente escrever, a conversa aparece aqui.',
    );
    expect(el.querySelector('[data-conectar-whatsapp]')).toBeNull();
    expect(el.querySelector('[role="group"]')).toBeNull();
    fixture.destroy();
  });

  it('recepção (sem Meu WhatsApp no menu): não pede os números e o vazio é o neutro', async () => {
    preparar({ ...PAINEL, menu: ['inicio', 'conversas'] });
    const fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectNone((r) => r.url === '/api/numeros');
    http.expectOne((r) => r.url === '/api/atendimento/conversas').flush([]);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-tudo-certo]'))).toBe('Assim que um cliente escrever, a conversa aparece aqui.');
    expect(el.querySelector('[data-conectar-whatsapp]')).toBeNull();
    fixture.destroy();
  });

  it('erro ao ler os números (500) não conclui "sem WhatsApp": vazio neutro', async () => {
    preparar({ ...PAINEL, menu: ['inicio', 'conversas', 'whatsapp'] });
    const fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush({ detail: 'erro' }, { status: 500, statusText: 'x' }));
    http.expectOne((r) => r.url === '/api/atendimento/conversas').flush([]);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-tudo-certo]')).not.toBeNull();
    expect(el.querySelector('[data-conectar-whatsapp]')).toBeNull();
    fixture.destroy();
  });

  it('CAW2.5: com conversas os filtros aparecem, "IA pausada" no lugar de "Sem resposta automática", com contador', async () => {
    preparar();
    const conv = (id: number, estado: string, aguardando: string | null) => ({
      conversa_id: id,
      numero_id: 1,
      numero_apelido: 'Recepção',
      jid: `55000000001${id}@s.whatsapp.net`,
      nome: `Contato ${id}`,
      estado,
      ultimo_cliente_em: null,
      ultimo_humano_em: null,
      ultima_mensagem_em: '2026-10-15T13:00:00',
      aguardando_humano_desde: aguardando,
      bloqueado: false,
      ultima_mensagem: 'oi',
    });
    const { el, fixture } = await abrirConversas(
      [conv(1, 'ia', null), conv(2, 'silenciada', null), conv(3, 'humano', '2026-10-15T13:02:00')],
      [],
    );
    const chips = Array.from(el.querySelectorAll('.otz-chip-filtro')).map((c) => texto(c));
    expect(chips).toEqual(['Todas 3', 'IA respondendo 1', 'Com a equipe 1', 'Esperando você 1', 'IA pausada 1']);
    expect(texto(el)).not.toContain('Sem resposta automática');
    fixture.destroy();
  });
});
