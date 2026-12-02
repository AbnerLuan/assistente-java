// Spec AG8 (CAG8.3, CAG8.5, DAG8.6, DAG8.7): a aba Agenda da ficha (situação, indicadores e o atalho para a agenda do cliente, tudo pelo acesso `ver` da equipe) e, na aba Técnico, o filtro de
// origem "agenda" nos logs e o quadro "Uso da IA na agenda". API simulada; dados sintéticos.
import { RouterTestingHarness } from '@angular/router/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { bombear, el, limparBed, prepararBed, texto } from '../test/spec39';
import { FichaDoClienteRaiz } from './ficha-do-cliente-raiz';
import { AgendaDoClientePage } from './operacao-na-ficha/agenda-do-cliente.page';
import { TecnicoDoClientePage } from './tecnico/tecnico-do-cliente.page';

const TOKEN_VER = 'ACESSO.VER.sintetico';
let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({
    relogio: false,
    rotas: [
      {
        path: '',
        component: FichaDoClienteRaiz,
        children: [
          { path: 'equipe/clientes/:id/agenda', component: AgendaDoClientePage },
          { path: 'equipe/clientes/:id/tecnico', component: TecnicoDoClientePage },
        ],
      },
    ],
  });
});
afterEach(() => limparBed());

const auth = (r: TestRequest) => r.request.headers.get('Authorization');

async function abrir(aba: 'agenda' | 'tecnico'): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(`/equipe/clientes/2/${aba}`);
  http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'Cliente B' } });
  const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
  expect(abertura.request.body).toEqual({ modo: 'ver' });
  abertura.flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
  await bombear(h.fixture);
  return h;
}

const SITUACAO = {
  ligada: true,
  agenda_ativa: true,
  modo_ia: 'automatico',
  fuso: 'America/Sao_Paulo',
  servicos: { ativos: 4, marcaveis_pela_ia: 3 },
  recursos: { profissionais: 2, salas: 1, equipamentos: 0 },
  numeros: { total: 1, numero_ids: [201] },
  confirmacao: { ativa: true, hora: '17:00' },
  lembrete: { ativo: true, minutos_antes: 120 },
  lista_de_espera: true,
};

describe('Aba Agenda da ficha (CAG8.3)', () => {
  it('a aba existe, abre o acesso ver e lê a situação e os indicadores pelo token do acesso (nunca o da equipe)', async () => {
    const h = await abrir('agenda');
    const situacao = http.expectOne('/api/cliente/agenda/situacao');
    expect(auth(situacao)).toBe(`Bearer ${TOKEN_VER}`);
    situacao.flush(SITUACAO);
    await bombear(h.fixture);
    const indicadores = http.expectOne((x) => x.url === '/api/cliente/indicadores/agenda');
    expect(auth(indicadores)).toBe(`Bearer ${TOKEN_VER}`);
    indicadores.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    await bombear(h.fixture);
    const tela = el(h.fixture);
    expect(texto(tela.querySelector('[data-abas-da-ficha]'))).toContain('Agenda');
    expect(texto(tela.querySelector('[data-cliente]'))).toBe('Cliente B');
    expect(texto(tela.querySelector('[data-agenda-ativa]'))).toBe('Ativa');
    expect(texto(tela.querySelector('[data-servicos]'))).toBe('4 ativos, 3 marcáveis pela IA');
    expect(texto(tela.querySelector('[data-confirmacao]'))).toBe('Ligada, às 17:00');
    expect(texto(tela.querySelector('[data-lembrete]'))).toBe('120 min antes');
    expect(tela.querySelector('[data-grupo]')).toBeNull();
    expect(tela.querySelector('[data-abrir-agenda]')).not.toBeNull();
    expect(JSON.stringify({ ...localStorage })).not.toContain(TOKEN_VER);
  });

  it('função desligada para o cliente: só o aviso, sem atalho e sem indicadores', async () => {
    const h = await abrir('agenda');
    http.expectOne('/api/cliente/agenda/situacao').flush({ ligada: false });
    await bombear(h.fixture);
    http.expectNone((x) => x.url === '/api/cliente/indicadores/agenda');
    expect(el(h.fixture).querySelector('[data-agenda-desligada]')).not.toBeNull();
    expect(el(h.fixture).querySelector('[data-abrir-agenda]')).toBeNull();
  });
});

describe('Técnico: agenda (CAG8.5)', () => {
  it('o quadro "Uso da IA na agenda" lê pelo acesso, mostra os números e omite os comandos enquanto a AG7 não os grava', async () => {
    const h = await abrir('tecnico');
    http.expectOne('/api/conversas').flush([]);
    el(h.fixture).querySelector<HTMLButtonElement>('[data-parte-botao="uso-da-ia"]')!.click();
    await bombear(h.fixture);
    const uso = http.expectOne((x) => x.url === '/api/cliente/agenda/uso-da-ia');
    expect(auth(uso)).toBe(`Bearer ${TOKEN_VER}`);
    expect(uso.request.params.get('desde')).toBeTruthy();
    uso.flush({
      periodo: { desde: '2026-11-03', ate: '2026-12-02', dias: 30 },
      pedidos_com_ferramentas: 4,
      voltas_por_pedido: { media: 2.5, p90: 4 },
      fora_do_contrato_com_ferramenta: 1,
      marcacoes_pela_ia: 2,
      custo_das_marcacoes_usd: 0.04,
      custo_por_marcacao_usd: 0.02,
      envios_ativos: [{ tipo: 'confirmacao', estado: 'enviada', total: 2 }],
    });
    await bombear(h.fixture);
    const tela = el(h.fixture);
    expect(texto(tela.querySelector('[data-pedidos]'))).toBe('4');
    expect(texto(tela.querySelector('[data-voltas]'))).toBe('média 2.5, p90 4');
    expect(texto(tela.querySelector('[data-custo-por-marcacao]'))).toContain('0,02');
    expect(tela.querySelector('[data-comandos]')).toBeNull();
    expect(texto(tela.querySelector('[data-envio]'))).toContain('Confirmação');
  });

  it('o filtro de origem "agenda" dos logs vira parâmetro, e a origem aparece como "Agenda"', async () => {
    const h = await abrir('tecnico');
    http.expectOne('/api/conversas').flush([]);
    el(h.fixture).querySelector<HTMLButtonElement>('[data-parte-botao="logs"]')!.click();
    await bombear(h.fixture);
    http.expectOne((x) => x.url === '/api/logs').flush({ itens: [], proximo: null });
    await bombear(h.fixture);
    const origem = el(h.fixture).querySelector<HTMLSelectElement>('[data-filtro="origem"]')!;
    origem.value = 'agenda';
    origem.dispatchEvent(new Event('change'));
    const filtrada = http.expectOne((x) => x.url === '/api/logs');
    expect(filtrada.request.params.get('origem')).toBe('agenda');
    expect(auth(filtrada)).toBe(`Bearer ${TOKEN_VER}`);
    filtrada.flush({ itens: [{ id: 1, criado_em: '2026-12-01T10:00:00.000', nivel: 'INFO', origem: 'agenda', mensagem: 'Agenda: volta', traceback: null }], proximo: null });
    await bombear(h.fixture);
    expect(texto(el(h.fixture).querySelector('[data-parte="logs"] tbody tr[data-id]'))).toContain('Agenda');
  });
});
