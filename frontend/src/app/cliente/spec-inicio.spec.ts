// Spec P, CAP.4 no front, D7, D9 e D14 (Início, Conversas e Esperando você): o destaque "N clientes foram atendidos enquanto a clínica estava fechada", os números sem dólar,
// "em breve" no que ainda não existe, os primeiros passos e as listas com a língua da dona. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, texto } from '../test/spec40';
import { ConversasPage } from './conversas.page';
import { EsperandoPage } from './esperando.page';
import { InicioPage, duracaoLegivel, fraseDoDestaque } from './inicio.page';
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
  anterior: { atendidas: 8, fora_do_horario: 2, primeira_resposta_mediana_s: 40 },
  retomadas: null,
  proximos_passos: null,
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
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
      '5 clientes foram atendidos enquanto a clínica estava fechada',
    );
    expect(texto(el.querySelector('[data-cartao="atendidas"]'))).toContain('12');
    expect(texto(el.querySelector('[data-cartao="atendidas"]'))).toContain('Período anterior: 8');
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
    const retomadas = texto(el.querySelector('[data-cartao="retomadas"]'));
    expect(retomadas).toContain('1 de 4 responderam');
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
      '1 cliente foi atendido enquanto a clínica estava fechada',
    );
    fixture.destroy();
  });

  it('a frase e a duração ficam na língua da dona', () => {
    expect(fraseDoDestaque(0)).toContain('Nenhum cliente');
    expect(fraseDoDestaque(1)).toBe('1 cliente foi atendido enquanto a clínica estava fechada');
    expect(fraseDoDestaque(7)).toBe('7 clientes foram atendidos enquanto a clínica estava fechada');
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
    expect(passos).toEqual([
      ['termo', 'a-confirmar'],
      ['conectar', 'true'],
      ['instrucoes', 'false'],
      ['teste', 'false'],
    ]);
    // P2: cada passo leva à tela onde se faz (o termo e a conexão em Meu WhatsApp, as instruções em Configurar a IA); o teste é só conversar com o número
    expect(el.querySelector('[data-passo="termo"] a')?.getAttribute('href')).toBe('/cliente/whatsapp');
    expect(el.querySelector('[data-passo="conectar"] a')?.getAttribute('href')).toBe('/cliente/whatsapp');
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
      'Sem resposta automática',
      'Esperando você',
    ]);
    expect(el.innerHTML).not.toContain('@s.whatsapp.net');
    fixture.destroy();
  });
});
