// Spec O, O4 (CAO4.1, CAO.T): as abas Conversas e Indicadores da ficha do cliente. API simulada (HttpTestingController); só dados sintéticos.
// Conferem-se: o acesso `ver` da F4 abre ao entrar e todo pedido leva o token do acesso (nunca o da equipe); o token não vai ao armazenamento; a lista de conversas é a do cliente, o filtro
// "Esperando a equipe" vem com ?estado=aguardando e a conversa abre na própria ficha (nada leva à instalação); a conversa é só de leitura; os Indicadores mostram a "Saúde do sistema" e abrem
// a conversa na ficha; e o acesso se encerra ao sair (com a abertura em voo, ao trocar de cliente e ao vencer).
import { Component, signal } from '@angular/core';
import { HttpContext } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { AtendimentoConversaPage } from '../../atendimento/atendimento-conversa.page';
import { AtendimentoService } from '../../atendimento/atendimento.service';
import { CONTEXTO_DA_FICHA } from '../../atendimento/contexto-da-ficha';
import { Indicadores } from '../../core/api';
import { TOKEN_DO_CONTEXTO } from '../../core/token-do-contexto';
import { bombear, conversaLista, detalheConversa, el, limparBed, mensagem, prepararBed, texto } from '../../test/spec39';
import { AbasDaFicha } from '../abas-da-ficha';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';
import { ConversasDoClientePage } from './conversas-do-cliente.page';
import { IndicadoresDoClientePage } from './indicadores-do-cliente.page';

const TOKEN_EQUIPE = 'tok';
const TOKEN_VER = 'ACESSO.VER.sintetico';

let http: HttpTestingController;
let params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
let consulta: Record<string, string>;

beforeEach(() => {
  // Spec U5 lote 3, U7: em produção o AcessoNaFicha vem do pai da ficha (FichaDoClienteRaiz). Aqui a página é criada direto, então ela mesma o provê (destruí-la encerra o acesso,
  // como a saída da ficha). O acesso compartilhado entre as abas, pelas rotas de verdade, está em spec-u5-um-acesso-por-visita.spec.ts.
  for (const pagina of [ConversasDoClientePage, IndicadoresDoClientePage]) {
    TestBed.overrideComponent(pagina, { add: { providers: [AcessoNaFicha] } });
  }
  consulta = {};
  params = new BehaviorSubject(convertToParamMap({ id: '2' }));
  http = prepararBed({
    relogio: false,
    extra: [
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: { paramMap: convertToParamMap({ id: '2' }), get queryParamMap() { return convertToParamMap(consulta); } },
          paramMap: params,
          queryParams: of({}),
        },
      },
    ],
  });
});
afterEach(() => limparBed());


const auth = (r: TestRequest) => r.request.headers.get('Authorization');
const numeroDoCliente = { id: 201, instancia: 'i', apelido: 'Recepção', telefone: null, status: 'conectado', status_em: null, principal: true, ativo: true, destino_padrao: null, conversas: 0 };

async function abrir<T>(pagina: new () => T): Promise<ComponentFixture<T>> {
  const f = TestBed.createComponent(pagina);
  f.detectChanges();
  // a ficha (nome) e a abertura do acesso `ver` da F4
  http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'Cliente B' } });
  const acesso = http.expectOne('/api/equipe/clientes/2/acesso');
  expect(acesso.request.body).toEqual({ modo: 'ver' });
  expect(auth(acesso)).toBe(`Bearer ${TOKEN_EQUIPE}`);
  acesso.flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
  await bombear(f);
  return f;
}

function responderConversas(lista = [conversaLista(10, { numero_id: 201, numero_apelido: 'Recepção', nome: 'Bia da B' })]): void {
  for (const r of http.match((x) => x.url === '/api/atendimento/conversas')) r.flush(lista);
  for (const r of http.match((x) => x.url === '/api/numeros')) r.flush([numeroDoCliente]);
}

describe('Conversas na ficha (CAO4.1)', () => {
  it('abre o acesso ver ao entrar e todo pedido leva o token do acesso, nunca o da equipe, sem guardá-lo', async () => {
    const f = await abrir(ConversasDoClientePage);
    const lista = http.match((x) => x.url === '/api/atendimento/conversas');
    const numeros = http.match((x) => x.url === '/api/numeros');
    expect(lista.length).toBe(1);
    expect(numeros.length).toBe(1);
    for (const r of [...lista, ...numeros]) expect(auth(r)).toBe(`Bearer ${TOKEN_VER}`);
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
    expect(JSON.stringify({ ...localStorage })).not.toContain(TOKEN_VER);
    expect(texto(el(f).querySelector('[data-cliente]'))).toBe('Cliente B');
  });

  it('lista as conversas do cliente, abre cada uma na própria ficha e não leva à instalação', async () => {
    const f = await abrir(ConversasDoClientePage);
    responderConversas();
    await bombear(f);
    expect(texto(el(f))).toContain('Bia da B');
    expect(el(f).querySelector('a[href="/equipe/clientes/2/conversas/10"]')).not.toBeNull();
    expect(el(f).querySelector('a[href="/atendimento/10"]')).toBeNull();
    expect(el(f).querySelector('a[href="/atendimento/sombra"]')).toBeNull();
    expect(el(f).querySelector('a[href="/atendimento/aguardando"]')).toBeNull();
    // o filtro por número é o do cliente, e o título da tela do menu não se repete
    expect(el(f).querySelector('#atendimento-numero option[value="201"]')).not.toBeNull();
    expect(el(f).querySelector('#titulo-atendimento')).toBeNull();
  });

  it('as abas da ficha têm Conversas e Indicadores', async () => {
    const f = await abrir(ConversasDoClientePage);
    responderConversas();
    const abas = texto(el(f).querySelector('[data-abas-da-ficha]'));
    expect(abas).toContain('Conversas');
    expect(abas).toContain('Indicadores');
    expect(el(f).querySelector('a[data-aba="conversas"]')?.getAttribute('href')).toBe('/equipe/clientes/2/conversas');
    expect(el(f).querySelector('a[data-aba="indicadores"]')?.getAttribute('href')).toBe('/equipe/clientes/2/indicadores');
  });

  it('o filtro se chama "Esperando a equipe" e a fila geral abre a aba já filtrada', async () => {
    consulta = { estado: 'aguardando' };
    const f = TestBed.createComponent(ConversasDoClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'Cliente B' } });
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
    await bombear(f);
    const pedido = http.expectOne((x) => x.url === '/api/atendimento/conversas');
    expect(pedido.request.params.get('estado')).toBe('aguardando');
    expect(auth(pedido)).toBe(`Bearer ${TOKEN_VER}`);
    pedido.flush([conversaLista(11, { estado: 'humano', aguardando_humano_desde: '2026-10-16T10:00:00' })]);
    for (const r of http.match((x) => x.url === '/api/numeros')) r.flush([numeroDoCliente]);
    await bombear(f);
    const botoes = Array.from(el(f).querySelectorAll('.atendimento-lista__segmentado button')).map((b) => texto(b));
    expect(botoes).toContain('Esperando a equipe');
    expect(botoes).not.toContain('Aguardando');
    expect(el(f).querySelector('.atendimento-lista__segmentado button[aria-pressed="true"]')?.textContent?.trim()).toBe('Esperando a equipe');
  });

  it('sem consulta, a aba abre sem filtro de estado', async () => {
    await abrir(ConversasDoClientePage);
    const pedido = http.expectOne((x) => x.url === '/api/atendimento/conversas');
    expect(pedido.request.params.has('estado')).toBe(false);
    pedido.flush([]);
    for (const r of http.match((x) => x.url === '/api/numeros')) r.flush([]);
  });

  it('encerra o acesso ao sair da aba, com o token do acesso', async () => {
    const f = await abrir(ConversasDoClientePage);
    responderConversas();
    f.destroy();
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('sair com o acesso ainda abrindo: a resposta que chega depois é encerrada, sem acesso órfão e sem pedir conversas', async () => {
    const f = TestBed.createComponent(ConversasDoClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'B' } });
    const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
    f.destroy();
    abertura.flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
    http.expectNone((x) => x.url === '/api/atendimento/conversas');
  });

  it('trocar de cliente encerra o acesso do antigo, abre o do novo e cancela o pedido atrasado do antigo', async () => {
    const f = await abrir(ConversasDoClientePage);
    const atrasado = http.match((x) => x.url === '/api/atendimento/conversas');
    expect(atrasado.length).toBe(1);
    params.next(convertToParamMap({ id: '3' }));
    f.detectChanges();
    await bombear(f);
    const fimDeB = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fimDeB)).toBe(`Bearer ${TOKEN_VER}`);
    fimDeB.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne('/api/equipe/suporte/clientes/3').flush({ cliente: { id: 3, nome: 'Cliente C' } });
    http.expectOne('/api/equipe/clientes/3/acesso').flush({ token: 'ACESSO.DE.C', expira_em: 'x', cliente_id: 3, modo: 'ver' });
    await bombear(f);
    expect(atrasado[0].cancelled).toBe(true);
    const doNovo = http.match((x) => x.url === '/api/atendimento/conversas');
    expect(doNovo.length).toBe(1);
    expect(auth(doNovo[0])).toBe('Bearer ACESSO.DE.C');
    expect(el(f).querySelector('a[href="/equipe/clientes/3/conversas"]')).not.toBeNull();
  });

  it('se o acesso não abre, mostra o erro e não pede nenhum dado do cliente', async () => {
    const f = TestBed.createComponent(ConversasDoClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'B' } });
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    await bombear(f);
    expect(el(f).querySelector('[data-erro-acesso]')).not.toBeNull();
    http.expectNone((x) => x.url.startsWith('/api/atendimento/') || x.url === '/api/numeros');
  });

  it('acesso vencido: mostra "Acesso encerrado" e tira a lista', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const f = TestBed.createComponent(ConversasDoClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'B' } });
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_VER, expira_em: new Date(Date.now() + 1000).toISOString(), cliente_id: 2, modo: 'ver' });
    f.detectChanges();
    vi.advanceTimersByTime(1500);
    f.detectChanges();
    expect(texto(el(f).querySelector('[data-acesso-encerrado]'))).toContain('Acesso encerrado');
    expect(el(f).querySelector('app-atendimento-lista-page')).toBeNull();
    vi.useRealTimers();
  });

  it('a página da rota não tem alterações pendentes (a aba é só de leitura)', async () => {
    const f = TestBed.createComponent(ConversasDoClientePage);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
  });
});

@Component({
  selector: 'app-host-da-conversa',
  imports: [AtendimentoConversaPage],
  providers: [
    AtendimentoService,
    {
      provide: CONTEXTO_DA_FICHA,
      useValue: {
        clienteId: signal(2),
        httpContext: () => new HttpContext().set(TOKEN_DO_CONTEXTO, TOKEN_VER),
        numeros: signal([]),
        baseDasConversas: signal(['/equipe/clientes', 2, 'conversas']),
      },
    },
  ],
  template: '<app-atendimento-conversa-page [id]="10" />',
})
class HostDaConversa {}

describe('Conversa na ficha: só leitura (CAO4.1)', () => {
  it('lê pelo acesso do cliente, abre sem nenhuma ação que escreve e volta para a lista da aba', async () => {
    const f = TestBed.createComponent(HostDaConversa);
    f.detectChanges();
    const pedido = http.expectOne((x) => x.url === '/api/atendimento/conversas/10');
    expect(auth(pedido)).toBe(`Bearer ${TOKEN_VER}`);
    pedido.flush(
      detalheConversa({
        estado: 'humano',
        aguardando_humano_desde: '2026-10-16T10:00:00',
        mensagens: [mensagem(1, { texto: 'Oi, preciso de ajuda' })],
        motivo_transferencia: 'sem resposta',
      }),
    );
    await bombear(f);
    expect(texto(el(f))).toContain('Oi, preciso de ajuda');
    expect(texto(el(f))).toContain('Esperando a equipe');
    // nada que escreve: sem envio, sem assumir/devolver/silenciar, sem bloquear, sem apagar, sem a visão técnica, sem link para o número
    expect(el(f).querySelector('form')).toBeNull();
    expect(el(f).querySelector('[data-acao="assumir"]')).toBeNull();
    expect(el(f).querySelector('[data-acao="devolver"]')).toBeNull();
    expect(el(f).querySelector('[data-acao="silenciar"]')).toBeNull();
    expect(el(f).querySelector('[data-ver-tecnica]')).toBeNull();
    expect(texto(el(f))).not.toContain('Bloquear contato');
    expect(texto(el(f))).not.toContain('Apagar dados do cliente');
    expect(el(f).querySelector('a[href^="/numeros/"]')).toBeNull();
    expect(el(f).querySelector('[data-voltar-lista]')?.getAttribute('href')).toBe('/equipe/clientes/2/conversas');
  });
});

describe('Indicadores na ficha (CAO4.1)', () => {
  const t = (mediana: number | null) => ({ mediana_s: mediana, p90_s: mediana, amostras: mediana === null ? 0 : 2 });
  const totais = {
    volume: { conversas_atendidas: 4, contatos_novos: 2, mensagens_recebidas: 9 },
    ia: { ligada: true, conversas: 4, resolvidas: 1, taxa: 0.25 },
    tempos: { rodadas: 4, respondidas_ia: 3, respondidas_colaborador: 1, sem_resposta: 0, primeira_resposta: t(60), primeira_resposta_ia: t(60), primeira_resposta_colaborador: t(60), espera_transferencia: t(300) },
    transferencias: { total: 1, por_motivo: [{ motivo: 'ia', rotulo: 'pedida pela empresa', total: 1 }], sem_resposta: 0, com_realerta: 0 },
    fora_do_horario: { rodadas: 0, respondidas: 0 },
  };
  const indicadores = {
    ...totais,
    periodo: { desde: '2026-10-10', ate: '2026-10-16', dias: 7 },
    numero_id: null,
    numeros: [{ numero_id: 201, apelido: 'Recepção' }],
    por_numero: [],
    por_dia: [{ dia: '2026-10-16', conversas: 4, respondidas_ia: 3, respondidas_colaborador: 1 }],
    mapa_hora: Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0)),
    saude: {
      numeros: { conectados: 1, ativos: 1, lista: [{ numero_id: 201, apelido: 'Recepção', status: 'conectado', status_em: null }] },
      pedidos: 4,
      falhas: { total: 0, por_codigo: {} },
      duracao_ms: { mediana: 1000, p90: 2000, amostras: 4 },
      descartadas: { total: 0, por_motivo: {} },
    },
    sombra: { avaliadas: 0, boa: 0, taxa_boa: null },
    anterior: { desde: '2026-10-03', ate: '2026-10-09', ...totais },
    sem_resposta_min: 15,
  } as unknown as Indicadores;
  const semResposta = { total: 1, sem_resposta_min: 15, conversas: [{ conversa_id: 31, numero_id: 201, numero_apelido: 'Recepção', nome: 'Caio da B', desde: '2026-10-16T13:00:00', ultima_mensagem: null }] };

  function responder(): void {
    for (const r of http.match((x) => x.url === '/api/atendimento/indicadores')) r.flush(indicadores);
    for (const r of http.match((x) => x.url === '/api/atendimento/indicadores/sem-resposta')) r.flush(semResposta);
  }

  it('abre o acesso ver, pede os indicadores com o token do acesso e mostra a Saúde do sistema (só da equipe)', async () => {
    const f = await abrir(IndicadoresDoClientePage);
    const pedidos = http.match((x) => x.url.startsWith('/api/atendimento/indicadores'));
    expect(pedidos.length).toBeGreaterThan(0);
    for (const r of pedidos) expect(auth(r)).toBe(`Bearer ${TOKEN_VER}`);
    for (const r of pedidos) r.flush(r.request.url.endsWith('sem-resposta') ? semResposta : indicadores);
    await bombear(f);
    expect(texto(el(f))).toContain('Saúde do sistema');
    expect(texto(el(f).querySelector('[data-cliente]'))).toBe('Cliente B');
    expect(texto(el(f).querySelector('[data-abas-da-ficha]'))).toContain('Indicadores');
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
    expect(JSON.stringify({ ...localStorage })).not.toContain(TOKEN_VER);
    // nenhuma rota que a ficha chama é a de outro cliente nem a do menu sem token
    http.expectNone((x) => x.headers.get('Authorization') === `Bearer ${TOKEN_EQUIPE}` && x.url.startsWith('/api/atendimento/'));
  });

  it('o sem resposta agora abre a conversa na aba Conversas da ficha, nunca na instalação', async () => {
    const f = await abrir(IndicadoresDoClientePage);
    responder();
    await bombear(f);
    expect(el(f).querySelector('a[href="/equipe/clientes/2/conversas/31"]')).not.toBeNull();
    expect(el(f).querySelector('a[href="/atendimento/31"]')).toBeNull();
    expect(el(f).querySelector('a[href="/atendimento/sombra"]')).toBeNull();
    expect(el(f).querySelector('a[href^="/numeros/"]')).toBeNull();
  });

  it('encerra o acesso ao sair da aba', async () => {
    const f = await abrir(IndicadoresDoClientePage);
    responder();
    f.destroy();
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('sair com o acesso ainda abrindo: encerra o que chega depois e não pede indicadores', async () => {
    const f = TestBed.createComponent(IndicadoresDoClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'B' } });
    const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
    f.destroy();
    abertura.flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
    http.expectNone((x) => x.url.startsWith('/api/atendimento/'));
  });

  it('trocar de cliente cancela o pedido atrasado do antigo e pede os do novo com o token do novo', async () => {
    const f = await abrir(IndicadoresDoClientePage);
    const atrasados = http.match((x) => x.url.startsWith('/api/atendimento/indicadores'));
    params.next(convertToParamMap({ id: '3' }));
    f.detectChanges();
    await bombear(f);
    expect(atrasados.every((r) => r.cancelled)).toBe(true);
    http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual').flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne('/api/equipe/suporte/clientes/3').flush({ cliente: { id: 3, nome: 'Cliente C' } });
    http.expectOne('/api/equipe/clientes/3/acesso').flush({ token: 'ACESSO.DE.C', expira_em: 'x', cliente_id: 3, modo: 'ver' });
    await bombear(f);
    const doNovo = http.match((x) => x.url.startsWith('/api/atendimento/indicadores'));
    expect(doNovo.length).toBeGreaterThan(0);
    for (const r of doNovo) expect(auth(r)).toBe('Bearer ACESSO.DE.C');
  });

  it('a página da rota não tem alterações pendentes e a faixa de abas aceita o id do cliente', () => {
    const f = TestBed.createComponent(IndicadoresDoClientePage);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    const abas = TestBed.createComponent(AbasDaFicha);
    abas.componentRef.setInput('clienteId', 7);
    abas.detectChanges();
    expect(abas.nativeElement.querySelector('a[data-aba="conversas"]')?.getAttribute('href')).toBe('/equipe/clientes/7/conversas');
  });
});

