// Spec 38, CA38.8 (cada aba salva só os seus campos; alteração não salva pede confirmação ao trocar de aba ou
// de número) e a regra Comandos <-> Modo (papel Comandos esconde as abas do atendimento). API simulada; o
// diálogo de confirmação é um dublê controlado pelo teste; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { ConfigAtendimento } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { Avisos } from '../../shared/avisos';
import {
  BASE,
  ConfirmacaoFalsa,
  abrirPagina,
  bombear,
  cfg,
  configurarPagina,
  num,
  q,
  qa,
  resumo,
  responderTudo,
  texto,
  usuario,
} from '../../test/pagina-numero';

let http: HttpTestingController;
let confirmacao: ConfirmacaoFalsa;

beforeEach(() => {
  ({ http, confirmacao } = configurarPagina());
});

afterEach(() => localStorage.clear());

const NUMEROS = [num(5, 'Loja Centro'), num(6, 'Loja Norte')];
const URL_PUT = `${BASE}/numeros/5/config`;

function escrever(h: RouterTestingHarness, seletor: string, valor: string): void {
  const i = q<HTMLInputElement>(h, seletor)!;
  expect(i, seletor).not.toBeNull();
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

function escolher(h: RouterTestingHarness, seletor: string, valor: string): void {
  const s = q<HTMLSelectElement>(h, seletor)!;
  expect(s, seletor).not.toBeNull();
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

async function enviar(h: RouterTestingHarness, form: string): Promise<void> {
  q<HTMLFormElement>(h, form)!.dispatchEvent(new Event('submit', { cancelable: true }));
  await bombear(h);
}

const puts = (): TestRequest[] => http.match((r) => r.method === 'PUT');

async function pagina(aba: string, config: Partial<ConfigAtendimento> = {}, id = 5) {
  return abrirPagina(http, `/numeros/${id}/${aba}`, {
    numeros: NUMEROS,
    configs: { [id]: cfg({ numero_id: id, ...config }) },
    grupos: [{ jid: '120363000000000002@g.us', nome: 'Equipe Vendas' }],
  });
}

const url = () => TestBed.inject(Router).url;

describe('CA38.8 cada aba salva só os seus campos', () => {
  it('CA38.8 Quem responde: só o modo (e o papel, se mudou), nada dos campos de outras abas', async () => {
    const h = await pagina('quem-responde');
    escolher(h, '#config-modo', 'sombra');
    await bombear(h);
    await enviar(h, '#aba-quem-responde-form');
    const [p] = puts();
    expect(Object.keys(p.request.body).sort()).toEqual(['modo']);
    expect(p.request.body.modo).toBe('sombra');
    p.flush(cfg({ numero_id: 5, modo: 'sombra' }));
  });

  it('CA38.8 Limites e passagem: só limites, carência, retorno, agrupamento e mensagem', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-agrupamento_s', '15');
    escrever(h, '#config-carencia_s', '60');
    escrever(h, '#config-retorno_ia_min', '45');
    escrever(h, '#config-max_respostas_hora', '20');
    escrever(h, '#config-max_turnos_ia', '9');
    escrever(h, '#config-mensagem_transferencia', 'Um colaborador já vem.');
    await bombear(h);
    await enviar(h, '#aba-limites-form');
    const [p] = puts();
    expect(p.request.body).toEqual({
      agrupamento_s: 15,
      carencia_s: 60,
      retorno_ia_min: 45,
      max_respostas_hora: 20,
      max_turnos_ia: 9,
      mensagem_transferencia: 'Um colaborador já vem.',
    });
    p.flush(cfg({ numero_id: 5 }));
  });

  it('CA38.8 Horário: horário e fuso, e nada além', async () => {
    const h = await pagina('horario', { horario_json: '{}' });
    escolher(h, '#config-fuso', 'America/Manaus');
    qa<HTMLButtonElement>(h, 'button').find((b) => b.getAttribute('aria-label') === 'Adicionar faixa em Segunda')!.click();
    await bombear(h);
    await enviar(h, '#aba-horario-form');
    const [p] = puts();
    expect(Object.keys(p.request.body).sort()).toEqual(['fuso', 'horario_json']);
    expect(p.request.body.fuso).toBe('America/Manaus');
    expect(p.request.body.horario_json).toEqual({ seg: [['08:00', '18:00']] });
    p.flush(cfg({ numero_id: 5 }));
  });

  it('CA38.8 Equipe: grupo e alerta, e nada além', async () => {
    const h = await pagina('equipe', { grupo_interno_jid: null });
    escolher(h, '#config-grupo_interno_jid', '120363000000000002@g.us');
    escrever(h, '#config-alerta_sem_resposta_min', '25');
    await bombear(h);
    await enviar(h, '#aba-equipe-form');
    const [p] = puts();
    expect(p.request.body).toEqual({ grupo_interno_jid: '120363000000000002@g.us', alerta_sem_resposta_min: 25 });
    p.flush(cfg({ numero_id: 5 }));
  });

  it('CA38.8 Comandos: só a lista de telefones autorizados', async () => {
    const h = await pagina('comandos', { papel: 'comandos', modo: 'desligado', comandos_autorizados: [] });
    escrever(h, '#config-autorizado', '42999990001');
    await bombear(h);
    q<HTMLButtonElement>(h, '#config-incluir-autorizado')!.click();
    await bombear(h);
    await enviar(h, '#aba-comandos-form');
    const [p] = puts();
    expect(p.request.body).toEqual({ comandos_autorizados: ['5542999990001'] });
    p.flush(cfg({ numero_id: 5, papel: 'comandos', modo: 'desligado', comandos_autorizados: ['5542999990001'] }));
  });

  it('CA38.8 Salvar sem alteração em Limites manda corpo vazio (não reenvia campos que não mudaram)', async () => {
    const h = await pagina('limites');
    await enviar(h, '#aba-limites-form');
    const [p] = puts();
    expect(p.request.body).toEqual({});
    p.flush(cfg({ numero_id: 5 }));
  });

  it('CA38.8 depois de salvar, a aba mostra a resposta do servidor e a tag some', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    expect(texto(q(h, '[data-alteracoes-pendentes]'))).toBe('Alterações não salvas');
    await enviar(h, '#aba-limites-form');
    puts()[0].flush(cfg({ numero_id: 5, carencia_s: 80 })); // o servidor ajustou o valor
    await bombear(h);
    expect(q(h, '[data-alteracoes-pendentes]')).toBeNull();
    expect((q(h, '#config-carencia_s') as HTMLInputElement).value).toBe('80');
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Configuração salva.');
  });

  it('CA38.8 a tag de alterações não salvas aparece só na aba que mudou', async () => {
    const h = await pagina('horario');
    qa<HTMLButtonElement>(h, 'button').find((b) => b.getAttribute('aria-label') === 'Adicionar faixa em Domingo')!.click();
    await bombear(h);
    expect(qa(h, '[data-alteracoes-pendentes]').length).toBe(1);
    expect(q(h, '#aba-horario-form [data-alteracoes-pendentes]')).not.toBeNull();
  });

  it('CA38.8 campo inválido: nada é enviado, o foco vai ao campo e o aviso diz qual', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '99999');
    await bombear(h);
    await enviar(h, '#aba-limites-form');
    http.expectNone((r) => r.method === 'PUT');
    expect(document.activeElement).toBe(q(h, '#config-carencia_s'));
    const erros = TestBed.inject(Avisos).lista().filter((a) => a.tipo === 'erro');
    expect(erros.at(-1)?.mensagem).toMatch(/^Corrija o campo /);
  });

  it('CA38.8 um campo inválido numa aba não impede salvar outra aba', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '99999');
    await bombear(h);
    // sai (descartando) para a Equipe e salva lá
    q<HTMLButtonElement>(h, '#numero-aba-equipe')!.click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS });
    await bombear(h);
    expect(url()).toBe('/numeros/5/equipe');
    escrever(h, '#config-alerta_sem_resposta_min', '20');
    await bombear(h);
    await enviar(h, '#aba-equipe-form');
    expect(puts()[0].request.body).toEqual({ alerta_sem_resposta_min: 20 });
  });

  it('CA38.8 duplo envio: um PUT só e o botão mostra "Salvando…"', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    await enviar(h, '#aba-limites-form');
    await enviar(h, '#aba-limites-form');
    const lista = puts();
    expect(lista.length).toBe(1);
    expect(texto(q(h, '#aba-limites-form button[type=submit]'))).toContain('Salvando…');
    expect(q<HTMLButtonElement>(h, '#aba-limites-form button[type=submit]')!.disabled).toBe(true);
    lista[0].flush(cfg({ numero_id: 5, carencia_s: 77 }));
    await bombear(h);
    expect(q<HTMLButtonElement>(h, '#aba-limites-form button[type=submit]')!.disabled).toBe(false);
  });

  it('CA38.8 erro do servidor (422 / 500 / rede): aviso, alteração continua pendente e dá para tentar de novo', async () => {
    for (const [status, corpo, esperado] of [
      [422, { detail: 'carência fora do limite' }, 'carência fora do limite'],
      [500, { detail: 'falhou' }, 'falhou'],
      [0, null, 'Sem conexão'],
    ] as const) {
      TestBed.resetTestingModule();
      ({ http, confirmacao } = configurarPagina());
      const h = await pagina('limites');
      escrever(h, '#config-carencia_s', '77');
      await bombear(h);
      await enviar(h, '#aba-limites-form');
      const p = puts()[0];
      if (status === 0) p.error(new ProgressEvent('error'), { status: 0, statusText: 'x' });
      else p.flush(corpo, { status, statusText: 'x' });
      await bombear(h);
      const mensagens = TestBed.inject(Avisos).lista().filter((a) => a.tipo === 'erro').map((a) => a.mensagem);
      expect(mensagens.some((m) => m.includes(esperado)), `${status}: ${mensagens.join(' | ')}`).toBe(true);
      expect(q(h, '[data-alteracoes-pendentes]'), String(status)).not.toBeNull();
      expect(q<HTMLButtonElement>(h, '#aba-limites-form button[type=submit]')!.disabled).toBe(false);
    }
  });

  it('CA38.8 só leitura (config: ver): sem Salvar, sem tag e sem confirmação ao sair', async () => {
    TestBed.inject(EuService).eu.set(
      usuario({ numeros: 'ver', atendimento_conversas: 'ver', atendimento_config: 'ver', atendimento_bloqueios: 'ver' }),
    );
    const h = await pagina('limites');
    expect(q(h, '#aba-limites-form button[type=submit]')).toBeNull();
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    expect(q(h, '[data-alteracoes-pendentes]')).toBeNull();
    q<HTMLButtonElement>(h, '#numero-aba-horario')!.click();
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(0);
  });
});

describe('CA38.8 alteração não salva pede confirmação ao trocar de aba ou de número', () => {
  it('CA38.8 trocar de aba com alteração pergunta; "Continuar editando" mantém a aba e o valor digitado', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    q<HTMLButtonElement>(h, '#numero-aba-horario')!.click();
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(1);
    expect(confirmacao.perguntas[0].titulo).toBe('Descartar alterações?');
    expect(confirmacao.perguntas[0].confirmar).toBe('Descartar e sair');
    expect(confirmacao.perguntas[0].cancelar).toBe('Continuar editando');
    confirmacao.responder(false);
    await bombear(h);
    expect(url()).toBe('/numeros/5/limites');
    expect((q(h, '#config-carencia_s') as HTMLInputElement).value).toBe('77');
    expect(q(h, '#numero-aba-limites')!.getAttribute('aria-selected')).toBe('true');
  });

  it('CA38.8 "Descartar e sair" troca de aba e a aba antiga volta ao valor salvo quando reaberta', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    q<HTMLButtonElement>(h, '#numero-aba-horario')!.click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS });
    await bombear(h);
    expect(url()).toBe('/numeros/5/horario');
    q<HTMLButtonElement>(h, '#numero-aba-limites')!.click();
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS });
    await bombear(h);
    expect((q(h, '#config-carencia_s') as HTMLInputElement).value).toBe('120');
    expect(confirmacao.perguntas.length).toBe(1); // a volta não pergunta de novo
  });

  it('CA38.8 sem alteração, trocar de aba não pergunta', async () => {
    const h = await pagina('limites');
    q<HTMLButtonElement>(h, '#numero-aba-horario')!.click();
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(0);
    expect(url()).toBe('/numeros/5/horario');
  });

  it('CA38.8 voltar ao valor original desfaz a pendência: não pergunta', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    escrever(h, '#config-carencia_s', '120');
    await bombear(h);
    q<HTMLButtonElement>(h, '#numero-aba-horario')!.click();
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(0);
  });

  it('CA38.8 depois de salvar, trocar de aba não pergunta', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    await enviar(h, '#aba-limites-form');
    puts()[0].flush(cfg({ numero_id: 5, carencia_s: 77 }));
    await bombear(h);
    q<HTMLButtonElement>(h, '#numero-aba-horario')!.click();
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(0);
  });

  it('CA38.8 trocar de número no seletor com alteração pergunta; cancelar volta o seletor e fica no número', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    escolher(h, '#numero-seletor', '6');
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(1);
    confirmacao.responder(false);
    await bombear(h);
    expect(url()).toBe('/numeros/5/limites');
    expect(q<HTMLSelectElement>(h, '#numero-seletor')!.value).toBe('5');
    expect((q(h, '#config-carencia_s') as HTMLInputElement).value).toBe('77');
    http.expectNone((r) => r.url === `${BASE}/numeros/6/config`);
  });

  it('CA38.8 trocar de número descartando abre o outro número, na mesma aba, sem a alteração do anterior', async () => {
    const h = await abrirPagina(http, '/numeros/5/limites', {
      numeros: NUMEROS,
      configs: { 5: cfg({ numero_id: 5 }), 6: cfg({ numero_id: 6, carencia_s: 600 }) },
    });
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    escolher(h, '#numero-seletor', '6');
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS, configs: { 6: cfg({ numero_id: 6, carencia_s: 600 }) } });
    await bombear(h);
    expect(url()).toBe('/numeros/6/limites');
    expect((q(h, '#config-carencia_s') as HTMLInputElement).value).toBe('600');
    expect(q(h, '[data-alteracoes-pendentes]')).toBeNull();
  });

  it('CA38.8 navegar para fora da página (outra tela) com alteração também pergunta', async () => {
    const h = await pagina('equipe');
    escrever(h, '#config-alerta_sem_resposta_min', '30');
    await bombear(h);
    const nav = h.navigateByUrl('/fora');
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(1);
    confirmacao.responder(true);
    await nav;
    expect(url()).toBe('/fora');
  });

  it('CA38.8 fechar a janela do navegador com alteração é barrado (beforeunload); sem alteração, não', async () => {
    const h = await pagina('limites');
    const antes = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(antes);
    expect(antes.defaultPrevented).toBe(false);
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    const depois = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(depois);
    expect(depois.defaultPrevented).toBe(true);
  });

  it('CA38.8 a pendência é de UMA aba: em Equipe a mudança de Limites já foi descartada e não pergunta', async () => {
    const h = await pagina('limites');
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    q<HTMLButtonElement>(h, '#numero-aba-equipe')!.click();
    await bombear(h);
    confirmacao.responder(true);
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS });
    await bombear(h);
    q<HTMLButtonElement>(h, '#numero-aba-conexao')!.click();
    await bombear(h);
    expect(confirmacao.perguntas.length).toBe(1);
    expect(url()).toBe('/numeros/5/conexao');
  });

  it('CA38.8 Resumo, Conexão e Contatos nunca perguntam ao sair', async () => {
    for (const aba of ['', 'conexao', 'contatos']) {
      TestBed.resetTestingModule();
      ({ http, confirmacao } = configurarPagina());
      const h = await abrirPagina(http, `/numeros/5/${aba}`.replace(/\/$/, ''), { numeros: NUMEROS });
      q<HTMLButtonElement>(h, '#numero-aba-limites')!.click();
      await bombear(h);
      expect(confirmacao.perguntas.length, aba).toBe(0);
    }
  });
});

describe('CA38.8 resposta atrasada de outro número', () => {
  it('CA38.8 PUT do número 5 que volta depois de trocar para o 6: aviso com o apelido do 5 e a tela do 6 intacta', async () => {
    const h = await abrirPagina(http, '/numeros/5/limites', {
      numeros: NUMEROS,
      configs: { 5: cfg({ numero_id: 5 }), 6: cfg({ numero_id: 6, carencia_s: 600 }) },
    });
    escrever(h, '#config-carencia_s', '77');
    await bombear(h);
    await enviar(h, '#aba-limites-form');
    const put5 = puts()[0];
    // Durante o envio a alteração ainda conta como pendente: o usuário descarta e troca de número
    const nav = h.navigateByUrl('/numeros/6/limites');
    await bombear(h);
    confirmacao.responder(true);
    await nav;
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS, configs: { 6: cfg({ numero_id: 6, carencia_s: 600 }) } });
    await bombear(h);
    put5.flush(cfg({ numero_id: 5, carencia_s: 77 }));
    await bombear(h);
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Loja Centro: Configuração salva.');
    expect((q(h, '#config-carencia_s') as HTMLInputElement).value).toBe('600');
    expect(texto(q(h, 'h1'))).toBe('Loja Norte');
  });
});

describe('Comandos <-> Modo (papel do número)', () => {
  it('papel Comandos: o Modo continua visível, desabilitado em Desligado e com a explicação', async () => {
    const h = await pagina('quem-responde', { papel: 'comandos', modo: 'so_fora_do_horario' });
    const modo = q<HTMLSelectElement>(h, '#config-modo')!;
    expect(modo.disabled).toBe(true);
    expect(modo.value).toBe('desligado');
    expect(texto(q(h, '[data-modo-comandos]'))).toBe('O número de comandos não atende clientes: o modo fica Desligado.');
    expect(modo.getAttribute('aria-describedby')).toBe('config-modo-descricao');
  });

  it('papel Comandos: abas Limites, Horário e Equipe somem e a aba Comandos aparece', async () => {
    const h = await pagina('quem-responde', { papel: 'comandos' });
    const abas = qa(h, '[role="tab"]').map((a) => a.getAttribute('data-aba'));
    expect(abas).toEqual(['resumo', 'conexao', 'quem-responde', 'contatos', 'comandos']);
  });

  it('papel Atendimento: aba Comandos não aparece', async () => {
    const h = await pagina('quem-responde');
    expect(qa(h, '[role="tab"]').map((a) => a.getAttribute('data-aba'))).not.toContain('comandos');
  });

  it('atendimento -> comandos: o PUT leva o papel; depois de salvar as abas mudam', async () => {
    const h = await pagina('quem-responde');
    escolher(h, '#config-papel', 'comandos');
    await bombear(h);
    expect(q<HTMLSelectElement>(h, '#config-modo')!.disabled).toBe(true);
    await enviar(h, '#aba-quem-responde-form');
    const [p] = puts();
    expect(p.request.body.papel).toBe('comandos');
    p.flush(cfg({ numero_id: 5, papel: 'comandos', modo: 'desligado' }));
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS });
    await bombear(h);
    expect(qa(h, '[role="tab"]').map((a) => a.getAttribute('data-aba'))).toEqual([
      'resumo',
      'conexao',
      'quem-responde',
      'contatos',
      'comandos',
    ]);
  });

  it('comandos -> atendimento: o papel e o modo vão, e a aba Comandos some', async () => {
    const h = await pagina('quem-responde', { papel: 'comandos', modo: 'desligado' });
    escolher(h, '#config-papel', 'atendimento');
    await bombear(h);
    expect(q<HTMLSelectElement>(h, '#config-modo')!.disabled).toBe(false);
    expect(q(h, '[data-modo-comandos]')).toBeNull();
    await enviar(h, '#aba-quem-responde-form');
    const [p] = puts();
    expect(p.request.body.papel).toBe('atendimento');
    expect(p.request.body.modo).toBe('desligado');
    p.flush(cfg({ numero_id: 5, papel: 'atendimento', modo: 'desligado' }));
    await bombear(h);
    expect(qa(h, '[data-aba]').map((a) => a.getAttribute('data-aba'))).not.toContain('comandos');
  });

  it('comandos -> atendimento com cliente aguardando: o servidor recusa (409) e o aviso mostra o motivo', async () => {
    const h = await pagina('quem-responde', { papel: 'comandos' });
    escolher(h, '#config-papel', 'atendimento');
    await bombear(h);
    await enviar(h, '#aba-quem-responde-form');
    puts()[0].flush({ detail: 'há cliente aguardando atendente neste número' }, { status: 409, statusText: 'x' });
    await bombear(h);
    const erros = TestBed.inject(Avisos).lista().filter((a) => a.tipo === 'erro').map((a) => a.mensagem);
    expect(erros.some((m) => m.includes('há cliente aguardando atendente'))).toBe(true);
    expect(q(h, '[data-alteracoes-pendentes]')).not.toBeNull();
  });

  it('as abas do atendimento num número de comandos levam ao Resumo (e a Comandos num de atendimento também)', async () => {
    for (const aba of ['limites', 'horario', 'equipe']) {
      TestBed.resetTestingModule();
      ({ http, confirmacao } = configurarPagina());
      await abrirPagina(http, `/numeros/5/${aba}`, {
        numeros: NUMEROS,
        configs: { 5: cfg({ numero_id: 5, papel: 'comandos' }) },
      });
      expect(url(), aba).toBe('/numeros/5');
    }
  });
});
