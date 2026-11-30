// Spec O, O2 (CAO2.1, CAO2.2, CAO.T): a aba Qualidade da IA da ficha do cliente. API simulada (HttpTestingController); só dados sintéticos.
// Conferem-se: o acesso `ver` da F4 abre ao entrar; os pedidos levam o token do acesso (nunca o da equipe) e ele não vai ao armazenamento; as abas da ficha; o resumo da semana;
// o modo acompanhado só com o acesso de editar (motivo + confirmação); o 401 do acesso não derruba a sessão da equipe; o acesso se encerra ao sair da aba.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { Confirmacao } from '../../shared/confirmacao';
import { bombear, el, limparBed, prepararBed, texto } from '../../test/spec39';
import { AcessoNaFicha } from './acesso-na-ficha';
import { QualidadeDaIaPage } from './qualidade-da-ia.page';

const TOKEN_EQUIPE = 'tok';
const TOKEN_VER = 'ACESSO.VER.sintetico';
const TOKEN_EDITAR = 'ACESSO.EDITAR.sintetico';

let http: HttpTestingController;
let pergunta: ReturnType<typeof vi.fn>;
let params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;

beforeEach(() => {
  // Spec U5 lote 3, U7: em produção o AcessoNaFicha vem do pai da ficha (FichaDoClienteRaiz); aqui a página é criada direto e ela mesma o provê (destruí-la encerra o acesso)
  TestBed.overrideComponent(QualidadeDaIaPage, { add: { providers: [AcessoNaFicha] } });
  params = new BehaviorSubject(convertToParamMap({ id: '2' }));
  pergunta = vi.fn(() => of(true));
  http = prepararBed({
    relogio: false,
    extra: [
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: '2' }), queryParamMap: convertToParamMap({}) }, paramMap: params } },
      { provide: Confirmacao, useValue: { perguntar: pergunta } },
    ],
  });
});
afterEach(() => limparBed());

const auth = (r: TestRequest) => r.request.headers.get('Authorization');
const sugestao = {
  id: 5, conversa_id: 105, numero_id: 201, numero_apelido: 'Recepção', nome_cliente: 'Ana Exemplo', telefone: '5511900000001',
  mensagens_cliente: ['Oi'], acao: 'responder', mensagens: ['Olá!'], motivo: null, mensagem_cliente: null, erro: null, http_status: 200, duracao_ms: 1000,
  provedor: 'empresa', iniciado_em: '2026-10-16T14:30:00', concluido_em: '2026-10-16T14:30:01', resposta_atendente: null, respondida_em: null,
  avaliacao: null, avaliacao_nota: null,
};
const resumo = { total: 4, responder: 4, nao_responder: 0, transferir: 0, falhas: 0, avaliadas: 3, boa: 2, aceitavel: 1, ruim: 0, duracao_media_ms: 1000 };

async function abrirAba(): Promise<ComponentFixture<QualidadeDaIaPage>> {
  const f = TestBed.createComponent(QualidadeDaIaPage);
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

// Responde o que a aba pede logo depois de abrir o acesso (lista, resumos, números, configurações)
function responderCargaInicial(): void {
  for (const r of http.match((x) => x.url === '/api/atendimento/sugestoes')) r.flush([sugestao]);
  for (const r of http.match((x) => x.url === '/api/atendimento/sugestoes/resumo')) r.flush(resumo);
  for (const r of http.match((x) => x.url === '/api/numeros')) {
    r.flush([{ id: 201, instancia: 'i', apelido: 'Recepção', telefone: null, status: 'conectado', status_em: null, principal: true, ativo: true, destino_padrao: null, conversas: 0 }]);
  }
}

describe('Qualidade da IA na ficha', () => {
  it('abre o acesso ver ao entrar e todo pedido da aba leva o token do acesso, nunca o da equipe, sem guardá-lo', async () => {
    const f = await abrirAba();
    const lista = http.match((x) => x.url === '/api/atendimento/sugestoes');
    const numeros = http.match((x) => x.url === '/api/numeros');
    expect(lista.length).toBeGreaterThan(0);
    expect(numeros.length).toBe(1);
    for (const r of [...lista, ...numeros, ...http.match((x) => x.url.startsWith('/api/atendimento/'))]) {
      expect(auth(r)).toBe(`Bearer ${TOKEN_VER}`);
    }
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
    expect(JSON.stringify({ ...localStorage })).not.toContain(TOKEN_VER);
    expect(el(f).querySelector('[data-acesso]')?.getAttribute('data-modo')).toBe('ver');
  });

  it('mostra as abas da ficha com a Qualidade da IA e as sugestões daquele cliente', async () => {
    const f = await abrirAba();
    responderCargaInicial();
    await bombear(f);
    expect(texto(el(f).querySelector('[data-abas-da-ficha]'))).toContain('Qualidade da IA');
    expect(texto(el(f).querySelector('[data-cliente]'))).toBe('Cliente B');
    expect(texto(el(f))).toContain('Ana Exemplo');
    // a lista de números do filtro é a do cliente, e a tela não leva a rotas do cliente da instalação
    expect(el(f).querySelector('#sombra-numero option[value="201"]')).not.toBeNull();
    expect(el(f).querySelector('a[href="/atendimento/105"]')).toBeNull();
  });

  it('o resumo da semana mostra boas, aceitáveis e ruins', async () => {
    const f = await abrirAba();
    responderCargaInicial();
    await bombear(f);
    expect(texto(el(f).querySelector('[data-semana="boa"]'))).toBe('2');
    expect(texto(el(f).querySelector('[data-semana="aceitavel"]'))).toBe('1');
    expect(texto(el(f).querySelector('[data-semana="ruim"]'))).toBe('0');
  });

  it('em acesso só de ver, liga/desliga o modo e a avaliação ficam desabilitados', async () => {
    const f = await abrirAba();
    responderCargaInicial();
    for (const r of http.match((x) => x.url === '/api/atendimento/numeros/201/config')) {
      r.flush({ numero_id: 201, modo: 'desligado' });
    }
    await bombear(f);
    const ligar = el(f).querySelector<HTMLButtonElement>('[data-acao="ligar-modo"]');
    expect(ligar?.disabled).toBe(true);
    expect(el(f).querySelector('[data-dica-editar]')).not.toBeNull();
    expect(el(f).querySelector('.sombra__segmentado')).toBeNull();
  });

  it('passar a editar pede o motivo, usa a rota do acesso e libera ligar o modo acompanhado com confirmação', async () => {
    const f = await abrirAba();
    responderCargaInicial();
    for (const r of http.match((x) => x.url === '/api/atendimento/numeros/201/config')) r.flush({ numero_id: 201, modo: 'desligado' });
    await bombear(f);
    el(f).querySelector<HTMLButtonElement>('[data-acao="passar-a-editar"]')!.click();
    f.detectChanges();
    const confirmar = el(f).querySelector<HTMLButtonElement>('[data-acao="confirmar-editar"]')!;
    expect(confirmar.disabled).toBe(true);
    const campo = el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    campo.value = 'ab';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(confirmar.disabled).toBe(true);
    campo.value = 'Ligar o acompanhamento a pedido do cliente';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(confirmar.disabled).toBe(false);
    confirmar.click();
    const edicao = http.expectOne('/api/equipe/acesso-atual/editar');
    expect(edicao.request.body).toEqual({ motivo: 'Ligar o acompanhamento a pedido do cliente' });
    expect(auth(edicao)).toBe(`Bearer ${TOKEN_VER}`);
    edicao.flush({ token: TOKEN_EDITAR, expira_em: 'x', cliente_id: 2, modo: 'editar' });
    await bombear(f);
    expect(el(f).querySelector('[data-acesso]')?.getAttribute('data-modo')).toBe('editar');
    // a avaliação aparece e o modo pode ser ligado
    expect(el(f).querySelector('.sombra__segmentado')).not.toBeNull();
    el(f).querySelector<HTMLButtonElement>('[data-acao="ligar-modo"]')!.click();
    expect(pergunta).toHaveBeenCalledTimes(1);
    const put = http.expectOne((x) => x.method === 'PUT' && x.url === '/api/atendimento/numeros/201/config');
    expect(put.request.body).toEqual({ modo: 'sombra' });
    expect(auth(put)).toBe(`Bearer ${TOKEN_EDITAR}`);
    put.flush({ numero_id: 201, modo: 'sombra' });
    await bombear(f);
    expect(texto(el(f).querySelector('[data-modo-do-numero]'))).toBe('Acompanhado (sombra)');
    expect(el(f).querySelector('[data-acao="desligar-modo"]')).not.toBeNull();
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
  });

  it('não muda o modo quando a confirmação é recusada', async () => {
    pergunta.mockReturnValue(of(false));
    const f = await abrirAba();
    responderCargaInicial();
    for (const r of http.match((x) => x.url === '/api/atendimento/numeros/201/config')) r.flush({ numero_id: 201, modo: 'desligado' });
    await bombear(f);
    el(f).querySelector<HTMLButtonElement>('[data-acao="passar-a-editar"]')!.click();
    f.detectChanges();
    const campo = el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    campo.value = 'Motivo suficiente';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    el(f).querySelector<HTMLButtonElement>('[data-acao="confirmar-editar"]')!.click();
    http.expectOne('/api/equipe/acesso-atual/editar').flush({ token: TOKEN_EDITAR, expira_em: 'x', cliente_id: 2, modo: 'editar' });
    await bombear(f);
    el(f).querySelector<HTMLButtonElement>('[data-acao="ligar-modo"]')!.click();
    http.expectNone((x) => x.method === 'PUT');
  });

  it('um 401 do acesso não derruba a sessão da equipe', async () => {
    const f = await abrirAba();
    for (const r of http.match((x) => x.url === '/api/atendimento/sugestoes')) {
      r.flush({ detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    }
    await bombear(f);
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_EQUIPE);
  });

  it('encerra o acesso ao sair da aba', async () => {
    const f = await abrirAba();
    responderCargaInicial();
    f.destroy();
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('se o acesso não abre, mostra o erro e não pede nenhum dado do cliente', async () => {
    const f = TestBed.createComponent(QualidadeDaIaPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'B' } });
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    await bombear(f);
    expect(el(f).querySelector('[data-erro-acesso]')).not.toBeNull();
    http.expectNone((x) => x.url.startsWith('/api/atendimento/') || x.url === '/api/numeros');
  });

  it('sair com o acesso ainda abrindo: a resposta que chega depois é encerrada, sem acesso órfão', async () => {
    const f = TestBed.createComponent(QualidadeDaIaPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'B' } });
    const abertura = http.expectOne('/api/equipe/clientes/2/acesso');
    f.destroy();
    abertura.flush({ token: TOKEN_VER, expira_em: 'x', cliente_id: 2, modo: 'ver' });
    const fim = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fim)).toBe(`Bearer ${TOKEN_VER}`);
    fim.flush(null, { status: 204, statusText: 'No Content' });
    http.expectNone((x) => x.url === '/api/atendimento/sugestoes');
  });

  it('sair com "passar a editar" em voo: encerra o ver atual e o editar que chega depois', async () => {
    const f = await abrirAba();
    responderCargaInicial();
    for (const r of http.match((x) => x.url === '/api/atendimento/numeros/201/config')) r.flush({ numero_id: 201, modo: 'desligado' });
    await bombear(f);
    el(f).querySelector<HTMLButtonElement>('[data-acao="passar-a-editar"]')!.click();
    f.detectChanges();
    const campo = el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    campo.value = 'Motivo suficiente';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    el(f).querySelector<HTMLButtonElement>('[data-acao="confirmar-editar"]')!.click();
    const edicao = http.expectOne('/api/equipe/acesso-atual/editar');
    f.destroy();
    const doVer = http.expectOne((x) => x.method === 'DELETE' && x.headers.get('Authorization') === `Bearer ${TOKEN_VER}`);
    doVer.flush(null, { status: 204, statusText: 'No Content' });
    edicao.flush({ token: TOKEN_EDITAR, expira_em: 'x', cliente_id: 2, modo: 'editar' });
    const doEditar = http.expectOne((x) => x.method === 'DELETE' && x.headers.get('Authorization') === `Bearer ${TOKEN_EDITAR}`);
    doEditar.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('trocar de cliente (A para B) encerra o acesso de A, abre o de B e ignora a resposta atrasada de A', async () => {
    const f = await abrirAba();
    // um pedido de A ainda em voo
    const atrasado = http.match((x) => x.url === '/api/numeros');
    expect(atrasado.length).toBe(1);
    params.next(convertToParamMap({ id: '3' }));
    f.detectChanges();
    await bombear(f);
    const fimDeA = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/equipe/acesso-atual');
    expect(auth(fimDeA)).toBe(`Bearer ${TOKEN_VER}`);
    fimDeA.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne('/api/equipe/suporte/clientes/3').flush({ cliente: { id: 3, nome: 'Cliente C' } });
    const aberturaDeB = http.expectOne('/api/equipe/clientes/3/acesso');
    aberturaDeB.flush({ token: 'ACESSO.DE.C', expira_em: 'x', cliente_id: 3, modo: 'ver' });
    await bombear(f);
    // o pedido atrasado de A foi cancelado: a resposta dele nunca chega ao cliente novo
    expect(atrasado[0].cancelled).toBe(true);
    expect(texto(el(f))).not.toContain('NUMERO-DE-A');
    const doNovo = http.match((x) => x.url === '/api/numeros');
    expect(doNovo.length).toBe(1);
    expect(auth(doNovo[0])).toBe('Bearer ACESSO.DE.C');
  });

  it('o diálogo de ligar nomeia o modo atual e avisa quando o número está respondendo', async () => {
    const f = await abrirAba();
    responderCargaInicial();
    for (const r of http.match((x) => x.url === '/api/atendimento/numeros/201/config')) r.flush({ numero_id: 201, modo: 'ia_primeiro' });
    await bombear(f);
    el(f).querySelector<HTMLButtonElement>('[data-acao="passar-a-editar"]')!.click();
    f.detectChanges();
    const campo = el(f).querySelector<HTMLTextAreaElement>('[data-motivo]')!;
    campo.value = 'Motivo suficiente';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    el(f).querySelector<HTMLButtonElement>('[data-acao="confirmar-editar"]')!.click();
    http.expectOne('/api/equipe/acesso-atual/editar').flush({ token: TOKEN_EDITAR, expira_em: 'x', cliente_id: 2, modo: 'editar' });
    await bombear(f);
    el(f).querySelector<HTMLButtonElement>('[data-acao="ligar-modo"]')!.click();
    const arg = pergunta.mock.calls[0][0] as { mensagem: string; perigo: boolean };
    expect(arg.mensagem).toContain('está respondendo aos contatos (IA primeiro)');
    expect(arg.mensagem).toContain('passará a só sugerir');
    expect(arg.perigo).toBe(true);
  });

  it('acesso vencido: mostra "Acesso encerrado" e tira a tela de sugestões', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const f = TestBed.createComponent(QualidadeDaIaPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'B' } });
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: TOKEN_VER, expira_em: new Date(Date.now() + 1000).toISOString(), cliente_id: 2, modo: 'ver' });
    f.detectChanges();
    vi.advanceTimersByTime(1500);
    f.detectChanges();
    expect(texto(el(f).querySelector('[data-acesso-encerrado]'))).toContain('Acesso encerrado');
    expect(el(f).querySelector('app-sombra-page')).toBeNull();
    vi.useRealTimers();
  });
});
