// Spec O, O5 (CAO5.1, CAO5.2): a tela Administração > Acessos do cliente. API simulada (HttpTestingController); só dados sintéticos.
// Conferem-se: toda função aparece desligada para o cliente novo; ligar e desligar pedem o motivo (3 a 500) e vão com ele; o limite de números tem entrada numérica e também pede o motivo;
// o histórico mostra quem, quando e por quê; trocar de cliente pede os acessos do outro; o erro do servidor aparece; nenhum texto novo com "clínica".
import { HttpTestingController } from '@angular/common/http/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { bombear, el, limparBed, prepararBed, texto } from '../../test/spec39';
import { AcessosDoClientePage } from './acessos-do-cliente.page';
import { AcessosDoCliente } from './acessos-do-cliente.service';

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({
    relogio: false,
    rotas: [
      { path: 'equipe/acessos', component: AcessosDoClientePage },
      { path: 'equipe/acessos/:id', component: AcessosDoClientePage },
    ],
  });
});
afterEach(() => limparBed());

const CLIENTES = [
  { id: 1, nome: 'Cliente da instalação', situacao: 'ativo' },
  { id: 2, nome: 'Cliente B', situacao: 'ativo' },
];

function acessos(extra: Partial<AcessosDoCliente> = {}): AcessosDoCliente {
  return {
    funcoes: [
      { funcao: 'envio_em_massa', rotulo: 'Envio em massa', descricao: 'Mandar a mesma mensagem a uma lista.', tipo: 'liga', ligada: false, limite: null, padrao: 0, maximo: null, motivo: null, por: null, em: null },
      { funcao: 'numeros_whatsapp', rotulo: 'Números de WhatsApp', descricao: 'Quantos números.', tipo: 'limite', ligada: true, limite: 1, padrao: 1, maximo: 100, motivo: null, por: null, em: null },
    ],
    historico: [],
    ...extra,
  };
}

async function abrir(url = '/equipe/acessos/2'): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  http.expectOne('/api/equipe/clientes').flush(CLIENTES);
  await bombear(h.fixture);
  return h;
}

function preencherMotivo(h: RouterTestingHarness, motivo: string): void {
  const campo = el(h.fixture).querySelector<HTMLInputElement>('[data-motivo]')!;
  campo.value = motivo;
  campo.dispatchEvent(new Event('input'));
  h.fixture.detectChanges();
}

describe('Acessos do cliente', () => {
  it('CAO5.1 cliente novo: todas as funções de liga aparecem desligadas e o limite de números no padrão', async () => {
    const h = await abrir();
    http.expectOne('/api/equipe/clientes/2/acessos').flush(acessos());
    await bombear(h.fixture);
    const envio = el(h.fixture).querySelector('[data-funcao="envio_em_massa"]')!;
    expect(envio.getAttribute('data-ligada')).toBe('false');
    expect(texto(envio.querySelector('[data-estado]'))).toBe('Desligada');
    expect(texto(envio.querySelector('[data-ultimo]'))).toContain('padrão');
    expect(texto(el(h.fixture).querySelector('[data-funcao="numeros_whatsapp"] [data-estado]'))).toBe('Limite: 1');
    expect(texto(el(h.fixture).querySelector('[data-sem-historico]'))).toContain('Nenhuma mudança');
    expect(texto(el(h.fixture)).toLowerCase()).not.toContain('clínica');
    expect(texto(el(h.fixture).querySelector('select'))).toContain('Deu Retorno (demonstração)');
  });

  it('CAO5.2 liberar pede o motivo, recusa motivo curto e manda ligada + motivo; depois relê os acessos', async () => {
    const h = await abrir();
    http.expectOne('/api/equipe/clientes/2/acessos').flush(acessos());
    await bombear(h.fixture);
    el(h.fixture).querySelector<HTMLButtonElement>('[data-funcao="envio_em_massa"] [data-acao="alternar"]')!.click();
    h.fixture.detectChanges();
    expect(texto(el(h.fixture).querySelector('[data-confirmacao-titulo]'))).toBe('Liberar Envio em massa?');
    preencherMotivo(h, 'ab');
    el(h.fixture).querySelector<HTMLButtonElement>('[data-confirmar]')!.click();
    h.fixture.detectChanges();
    http.expectNone((x) => x.method === 'PUT');
    expect(el(h.fixture).querySelector('[data-erro-motivo]')).not.toBeNull();
    preencherMotivo(h, 'Combinado com o cliente');
    el(h.fixture).querySelector<HTMLButtonElement>('[data-confirmar]')!.click();
    const put = http.expectOne((x) => x.method === 'PUT' && x.url === '/api/equipe/clientes/2/acessos/envio_em_massa');
    expect(put.request.body).toEqual({ ligada: true, motivo: 'Combinado com o cliente' });
    put.flush({});
    const relida = acessos({
      historico: [{ funcao: 'envio_em_massa', rotulo: 'Envio em massa', ligada: true, limite: null, motivo: 'Combinado com o cliente', por: 'Administrador', em: '2026-11-29T21:00:00Z' }],
    });
    relida.funcoes[0] = { ...relida.funcoes[0], ligada: true, motivo: 'Combinado com o cliente', por: 'Administrador', em: '2026-11-29T21:00:00Z' };
    http.expectOne('/api/equipe/clientes/2/acessos').flush(relida);
    await bombear(h.fixture);
    const envio = el(h.fixture).querySelector('[data-funcao="envio_em_massa"]')!;
    expect(texto(envio.querySelector('[data-estado]'))).toBe('Liberada');
    expect(texto(envio.querySelector('[data-acao="alternar"]'))).toBe('Desligar');
    expect(texto(el(h.fixture).querySelector('[data-mudanca]'))).toContain('Administrador');
    expect(texto(el(h.fixture).querySelector('[data-mudanca]'))).toContain('Combinado com o cliente');
  });

  it('CAO5.2 desligar também pede o motivo e manda ligada falso', async () => {
    const h = await abrir();
    const ligada = acessos();
    ligada.funcoes[0] = { ...ligada.funcoes[0], ligada: true, motivo: 'Antes', por: 'Administrador', em: '2026-11-29T21:00:00Z' };
    http.expectOne('/api/equipe/clientes/2/acessos').flush(ligada);
    await bombear(h.fixture);
    el(h.fixture).querySelector<HTMLButtonElement>('[data-funcao="envio_em_massa"] [data-acao="alternar"]')!.click();
    h.fixture.detectChanges();
    expect(texto(el(h.fixture).querySelector('[data-confirmacao-titulo]'))).toBe('Desligar Envio em massa?');
    preencherMotivo(h, 'Cliente pediu para suspender');
    el(h.fixture).querySelector<HTMLButtonElement>('[data-confirmar]')!.click();
    const put = http.expectOne((x) => x.method === 'PUT' && x.url === '/api/equipe/clientes/2/acessos/envio_em_massa');
    expect(put.request.body).toEqual({ ligada: false, motivo: 'Cliente pediu para suspender' });
    put.flush({});
    http.expectOne('/api/equipe/clientes/2/acessos').flush(acessos());
  });

  it('o limite de números tem entrada numérica, só aceita 1 a 100 diferente do atual e manda limite + motivo', async () => {
    const h = await abrir();
    http.expectOne('/api/equipe/clientes/2/acessos').flush(acessos());
    await bombear(h.fixture);
    const botao = el(h.fixture).querySelector<HTMLButtonElement>('[data-acao="ajustar-limite"]')!;
    const campo = el(h.fixture).querySelector<HTMLInputElement>('[data-limite]')!;
    expect(campo.type).toBe('number');
    expect(botao.disabled).toBe(true);
    for (const ruim of ['0', '101', '1', '']) {
      campo.value = ruim;
      campo.dispatchEvent(new Event('input'));
      h.fixture.detectChanges();
      expect(botao.disabled, ruim).toBe(true);
    }
    campo.value = '3';
    campo.dispatchEvent(new Event('input'));
    h.fixture.detectChanges();
    expect(botao.disabled).toBe(false);
    botao.click();
    h.fixture.detectChanges();
    expect(texto(el(h.fixture).querySelector('[data-confirmacao-titulo]'))).toBe('Ajustar o limite de Números de WhatsApp?');
    preencherMotivo(h, 'Três recepções');
    el(h.fixture).querySelector<HTMLButtonElement>('[data-confirmar]')!.click();
    const put = http.expectOne((x) => x.method === 'PUT' && x.url === '/api/equipe/clientes/2/acessos/numeros_whatsapp');
    expect(put.request.body).toEqual({ limite: 3, motivo: 'Três recepções' });
    put.flush({});
    http.expectOne('/api/equipe/clientes/2/acessos').flush(acessos());
  });

  it('trocar de cliente pede os acessos do outro e descarta a resposta atrasada do anterior', async () => {
    const h = await abrir();
    const doB = http.expectOne('/api/equipe/clientes/2/acessos');
    const select = el(h.fixture).querySelector<HTMLSelectElement>('[data-cliente]')!;
    select.value = '1';
    select.dispatchEvent(new Event('change'));
    await bombear(h.fixture);
    const doA = http.expectOne('/api/equipe/clientes/1/acessos');
    doB.flush(acessos());
    doA.flush(acessos({ historico: [{ funcao: 'envio_em_massa', rotulo: 'Envio em massa', ligada: true, limite: null, motivo: 'SO-DO-A', por: 'X', em: '2026-11-29T21:00:00Z' }] }));
    await bombear(h.fixture);
    expect(texto(el(h.fixture))).toContain('SO-DO-A');
    expect(texto(el(h.fixture).querySelector('[data-voltar-a-ficha]'))).toBe('Voltar à ficha');
  });

  it('sem cliente escolhido não pede acessos', async () => {
    const h = await abrir('/equipe/acessos');
    http.expectNone((x) => x.url.endsWith('/acessos'));
    expect(el(h.fixture).querySelector('[data-funcoes]')).toBeNull();
  });

  it('o erro do servidor aparece na tela', async () => {
    const h = await abrir('/equipe/acessos/2');
    http.expectOne('/api/equipe/clientes/2/acessos').flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    await bombear(h.fixture);
    expect(texto(el(h.fixture).querySelector('[data-erro]'))).toContain('Cliente não encontrado');
  });
});
