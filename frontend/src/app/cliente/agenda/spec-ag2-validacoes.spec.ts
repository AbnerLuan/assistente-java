// Spec AG2, CAG2.2 no front: as regras do modelo em português, junto do campo, antes de gravar; e o 422 do servidor no campo da linha certa.
import { HttpErrorResponse } from '@angular/common/http';
import { estabilizar, abrir, clicar, configuracao, configuracaoLigada, digitar, enviar, responder, servico, URL_CONFIG } from '../../test/ag2';
import { errosDoServidor, validarDias, validarNomeDaPessoa, validarServico } from './validacoes-da-agenda';
import { diasDoHorario } from '../editor-de-horario';

const OK = { nome: 'Limpeza', duracao: 60, pausaInicio: null, pausa: null, intervaloDepois: 0, nota: '' };

describe('Agenda: validações locais (CAG2.2)', () => {
  it('serviço válido não tem erro', () => {
    expect(validarServico(OK)).toEqual({});
  });

  it('nome vazio ou longo', () => {
    expect(validarServico({ ...OK, nome: '  ' })['nome']).toBe('Digite o nome do serviço.');
    expect(validarServico({ ...OK, nome: 'x'.repeat(81) })['nome']).toContain('até 80');
  });

  it('duração fora de 5 a 480', () => {
    expect(validarServico({ ...OK, duracao: 4 })['duracao_min']).toContain('entre 5 e 480');
    expect(validarServico({ ...OK, duracao: 481 })['duracao_min']).toContain('entre 5 e 480');
    expect(validarServico({ ...OK, duracao: null })['duracao_min']).toBeTruthy();
    expect(validarServico({ ...OK, duracao: 5 })['duracao_min']).toBeUndefined();
    expect(validarServico({ ...OK, duracao: 480 })['duracao_min']).toBeUndefined();
  });

  it('pausa sem o par', () => {
    expect(validarServico({ ...OK, pausaInicio: 10 })['pausa_min']).toContain('os dois');
    expect(validarServico({ ...OK, pausa: 10 })['pausa_inicio_min']).toContain('os dois');
  });

  it('pausa com menos de 5 min antes ou depois, e fora da duração', () => {
    expect(validarServico({ ...OK, pausaInicio: 4, pausa: 10 })['pausa_inicio_min']).toContain('pelo menos 5');
    expect(validarServico({ ...OK, pausaInicio: 10, pausa: 4 })['pausa_min']).toContain('pelo menos 5');
    // 60 min: a pausa de 10 a 55 acaba a menos de 5 min do fim
    expect(validarServico({ ...OK, pausaInicio: 10, pausa: 46 })['pausa_min']).toContain('antes do fim');
    expect(validarServico({ ...OK, pausaInicio: 10, pausa: 45 })).toEqual({});
  });

  it('arrumação de 0 a 120 e nota até 200', () => {
    expect(validarServico({ ...OK, intervaloDepois: 121 })['intervalo_depois_min']).toContain('0 a 120');
    expect(validarServico({ ...OK, intervaloDepois: -1 })['intervalo_depois_min']).toBeTruthy();
    expect(validarServico({ ...OK, nota: 'n'.repeat(201) })['nota_para_ia']).toContain('até 200');
    expect(validarServico({ ...OK, nota: 'n'.repeat(200) })['nota_para_ia']).toBeUndefined();
  });

  it('nome de quem atende: vazio e acima de 60', () => {
    expect(validarNomeDaPessoa('')).toBe('Digite o nome.');
    expect(validarNomeDaPessoa('x'.repeat(61))).toContain('até 60');
    expect(validarNomeDaPessoa('Carla')).toBeNull();
  });

  it('faixa invertida, incompleta e sobreposta', () => {
    const dias = (faixas: [string, string][]) => diasDoHorario({ seg: faixas });
    expect(validarDias(dias([['18:00', '08:00']]))['seg']).toContain('o fim precisa ser depois do começo');
    expect(validarDias(dias([['08:00', '08:00']]))['seg']).toBeTruthy();
    expect(validarDias(dias([['08:00', '12:00'], ['11:00', '18:00']]))['seg']).toContain('não podem se sobrepor');
    expect(validarDias(dias([['08:00', '12:00'], ['13:30', '18:00']]))).toEqual({});
    expect(validarDias(dias([['08:00', '']]))['seg']).toContain('preencha');
  });

  it('o 422 do servidor vira campo -> mensagem; sem campo, mensagem geral', () => {
    const e422 = new HttpErrorResponse({ status: 422, error: { detail: [{ loc: ['body', 'pausa_min'], msg: 'Pausa fora da duração.' }] } });
    expect(errosDoServidor(e422, 'x')).toEqual({ pausa_min: 'Pausa fora da duração.' });
    const texto = new HttpErrorResponse({ status: 422, error: { detail: 'Para ligar a agenda, cadastre pelo menos um serviço e um horário.' } });
    expect(errosDoServidor(texto, 'x')).toEqual({ _: 'Para ligar a agenda, cadastre pelo menos um serviço e um horário.' });
    expect(errosDoServidor(new Error('x'), 'padrão')).toEqual({ _: 'padrão' });
  });
});

describe('Agenda: validações na tela (CAG2.2)', () => {
  it('pausa sem o par: o erro aparece junto do campo, com aria-invalid, e nada é gravado', async () => {
    const t = await abrir(configuracaoLigada());
    await clicar(t, '[data-etapa="servicos"]');
    await clicar(t, '[data-mais-opcoes]');
    digitar(t, '[data-campo="pausa_inicio_min"]', '10');
    await enviar(t);
    const campo = t.el.querySelector('[data-campo="pausa_min"]') as HTMLInputElement;
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    const erro = t.el.querySelector(`#${campo.getAttribute('aria-describedby')}`);
    expect(erro?.textContent).toContain('Informe os dois');
    t.http.expectNone((r) => r.method !== 'GET');
  });

  it('nome vazio e duração fora do intervalo marcam a linha certa; as outras ficam limpas', async () => {
    const t = await abrir(configuracaoLigada());
    await clicar(t, '[data-etapa="servicos"]');
    await clicar(t, '[data-adicionar-servico]');
    const linhas = t.el.querySelectorAll('[data-servico]');
    expect(linhas.length).toBe(3);
    digitar(t, linhas[2].querySelector('[data-campo="duracao_min"]')!, 'outra', 'change');
    await estabilizar(t.fixture);
    digitar(t, t.el.querySelectorAll('[data-servico]')[2].querySelector('[data-campo="duracao_outra"]')!, '500');
    await enviar(t);
    const nova = t.el.querySelectorAll('[data-servico]')[2];
    expect(nova.querySelector('[data-campo="nome"]')?.getAttribute('aria-invalid')).toBe('true');
    expect(nova.textContent).toContain('Digite o nome do serviço.');
    expect(nova.textContent).toContain('entre 5 e 480 minutos');
    expect(t.el.querySelectorAll('[data-servico]')[0].querySelector('[data-erro-campo]')).toBeNull();
    t.http.expectNone((r) => r.method !== 'GET');
  });

  it('nota para a IA acima de 200 abre o "Mais opções" e mostra o erro', async () => {
    const t = await abrir(configuracaoLigada());
    await clicar(t, '[data-etapa="servicos"]');
    await clicar(t, '[data-mais-opcoes]');
    digitar(t, '[data-campo="nota_para_ia"]', 'n'.repeat(201));
    await enviar(t);
    expect(t.el.textContent).toContain('A nota para a IA pode ter até 200 letras.');
    t.http.expectNone((r) => r.method !== 'GET');
  });

  it('faixa invertida no horário: o aviso aparece e o PUT não sai', async () => {
    const t = await abrir(configuracaoLigada());
    await clicar(t, '[data-etapa="horarios"]');
    digitar(t, '[data-dia="seg"] input[type="time"]', '19:00');
    await enviar(t);
    expect(t.el.querySelector('[data-erro-dia]')?.textContent).toContain('o fim precisa ser depois do começo');
    t.http.expectNone((r) => r.method !== 'GET');
  });

  it('422 do servidor na segunda linha: o erro fica no campo dela e a primeira é gravada', async () => {
    const t = await abrir(configuracao());
    await clicar(t, '[data-etapa="servicos"]');
    await enviar(t);
    // (assistente: o passo atual é o 1; vai ao 2 pelo Continuar)
    await responder(t, 'GET', URL_CONFIG, configuracao());
    await clicar(t, '[data-adicionar-servico]');
    await clicar(t, '[data-adicionar-servico]');
    const nomes = t.el.querySelectorAll<HTMLInputElement>('[data-campo="nome"]');
    const duracoes = t.el.querySelectorAll<HTMLSelectElement>('[data-campo="duracao_min"]');
    digitar(t, nomes[0], 'Limpeza');
    digitar(t, duracoes[0], '60', 'change');
    digitar(t, nomes[1], 'Peeling');
    digitar(t, duracoes[1], '30', 'change');
    await enviar(t);
    await responder(t, 'POST', '/api/cliente/agenda/servicos', servico({ id: 10, nome: 'Limpeza' }), 201);
    await responder(t, 'POST', '/api/cliente/agenda/servicos', { detail: [{ loc: ['body', 'nome'], msg: 'Já existe um serviço com este nome.' }] }, 422);
    const linhas = t.el.querySelectorAll('[data-servico]');
    expect(linhas[0].querySelector('[data-erro-campo]')).toBeNull();
    expect(linhas[1].querySelector('[data-campo="nome"]')?.getAttribute('aria-invalid')).toBe('true');
    expect(linhas[1].textContent).toContain('Já existe um serviço com este nome.');
    // Não avançou: continua no passo dos serviços
    expect(t.el.querySelector('[data-passo="servicos"]')).toBeTruthy();
  });
});
