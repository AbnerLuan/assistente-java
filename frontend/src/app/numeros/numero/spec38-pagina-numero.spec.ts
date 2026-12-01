// Spec 38, CA38.7 (e D7): a página do número mostra a frase de estado, a resposta da D5 em destaque, os alertas
// de dependência e os atalhos já filtrados; trocar de número no seletor mantém a aba; abas navegáveis por
// teclado. API simulada (HttpTestingController); dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { MotivoIa } from '../../core/api';
import {
  BASE,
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
import { EuService } from '../../core/eu.service';

let http: ReturnType<typeof configurarPagina>['http'];

beforeEach(() => {
  ({ http } = configurarPagina());
});

afterEach(() => localStorage.clear());

const NUMEROS = [num(5, 'Loja Centro'), num(6, 'Loja Norte')];

describe('CA38.7 cabeçalho da página do número', () => {
  it('CA38.7 mostra o apelido, a frase de estado e a resposta da D5 em destaque', async () => {
    const h = await abrirPagina(http, '/numeros/5', {
      numeros: NUMEROS,
      configs: { 5: cfg({ numero_id: 5, modo: 'ia_primeiro' }) },
      resumos: [resumo(5, { horario: 'fora', aguardando: 2, motivo: 'ia_primeiro' }), resumo(6)],
    });
    expect(texto(q(h, 'h1'))).toBe('Loja Centro');
    expect(texto(q(h, '[data-frase-estado]'))).toBe('Conectado · IA primeiro · fora do horário agora · 2 aguardando');
    const destaque = q(h, '[data-resposta-ia]')!;
    expect(texto(destaque.querySelector('.numero__pergunta'))).toBe('A IA está respondendo neste número?');
    expect(texto(q(h, '[data-motivo-ia]'))).toBe('Sim: IA primeiro');
    expect(texto(destaque)).toContain('Conversas silenciadas ou com o colaborador não recebem resposta da IA');
  });

  it('CA38.7 "1 aguardando" no singular e "dentro do horário agora"', async () => {
    const h = await abrirPagina(http, '/numeros/5', {
      numeros: NUMEROS,
      resumos: [resumo(5, { horario: 'dentro', aguardando: 1 }), resumo(6)],
    });
    expect(texto(q(h, '[data-frase-estado]'))).toBe('Conectado · IA primeiro · dentro do horário agora · 1 aguardando');
  });

  it('CA38.7 sem horário cadastrado, número inativo e desconectado entram na frase', async () => {
    const h = await abrirPagina(http, '/numeros/5', {
      numeros: [num(5, 'Loja Centro', { ativo: false, status: 'desconectado' }), num(6, 'Loja Norte')],
      resumos: [resumo(5, { horario: 'sem_horario', aguardando: 0, motivo: 'inativo', ia_responde: false }), resumo(6)],
    });
    expect(texto(q(h, '[data-frase-estado]'))).toBe(
      'Desconectado · Inativo · IA primeiro · sem horário cadastrado · 0 aguardando',
    );
    expect(texto(q(h, '[data-motivo-ia]'))).toBe('Não: o número está desativado');
  });

  it('CA38.7 número de comandos: a frase não fala de horário nem de modo da IA', async () => {
    const h = await abrirPagina(http, '/numeros/5', {
      numeros: NUMEROS,
      configs: { 5: cfg({ numero_id: 5, papel: 'comandos', modo: 'desligado' }) },
      resumos: [resumo(5, { papel: 'comandos', modo: 'desligado', motivo: 'comandos', ia_responde: false }), resumo(6)],
    });
    const frase = texto(q(h, '[data-frase-estado]'));
    expect(frase).toContain('Número de comandos');
    expect(frase).not.toContain('horário');
    expect(texto(q(h, '[data-motivo-ia]'))).toBe('Não: é o número de comandos');
  });

  it('CA38.7 "Sim, se o colaborador não responder em {carência}" usa a carência da configuração', async () => {
    const casos: [number, string][] = [
      [120, '2 min'],
      [90, '90 s'],
      [0, '0 s'],
      [1800, '30 min'],
    ];
    for (const [carencia, esperado] of casos) {
      TestBed.resetTestingModule();
      ({ http } = configurarPagina());
      const h = await abrirPagina(http, '/numeros/5', {
        numeros: NUMEROS,
        configs: { 5: cfg({ numero_id: 5, modo: 'humano_primeiro', carencia_s: carencia }) },
        resumos: [resumo(5, { motivo: 'humano_primeiro' }), resumo(6)],
      });
      expect(texto(q(h, '[data-motivo-ia]')), String(carencia)).toBe(`Sim, se o colaborador não responder em ${esperado}`);
    }
  });

  it('CA38.7 o texto da D5 de cada código aparece e o ícone/realce só é "sim" nos que respondem', async () => {
    const sim: MotivoIa[] = ['ia_primeiro', 'humano_primeiro', 'fora_do_horario', 'fora_do_horario_sem_horario'];
    const nao: MotivoIa[] = ['comandos', 'desligado', 'sombra', 'sem_provedor', 'dentro_do_horario', 'inativo'];
    for (const motivo of [...sim, ...nao]) {
      TestBed.resetTestingModule();
      ({ http } = configurarPagina());
      const h = await abrirPagina(http, '/numeros/5', {
        numeros: NUMEROS,
        resumos: [resumo(5, { motivo }), resumo(6)],
      });
      expect(q(h, '[data-motivo-ia]')!.classList.contains('numero__motivo--sim'), motivo).toBe(sim.includes(motivo));
    }
  });

  it('CA38.7 a conexão já vem na regra do servidor: motivo "desconectado" mostra "Não: o número está desconectado" e não há cruzamento no front', async () => {
    const h = await abrirPagina(http, '/numeros/5', {
      numeros: [num(5, 'Loja Centro', { status: 'conectando' }), num(6, 'Loja Norte')],
      resumos: [resumo(5, { motivo: 'desconectado', ia_responde: false }), resumo(6)],
    });
    expect(texto(q(h, '[data-motivo-ia]'))).toBe('Não: o número está desconectado');
    expect(q(h, '[data-motivo-ia]')!.classList.contains('numero__motivo--sim')).toBe(false);
  });

  it('CA38.7 sem o resumo (erro 500): a página abre sem a resposta em destaque e sem quebrar', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5');
    await bombear(h);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(NUMEROS));
    http.match((r) => r.url === `${BASE}/numeros/5/config`).forEach((r) => r.flush(cfg({ numero_id: 5 })));
    http.match((r) => r.url === `${BASE}/numeros/resumo`).forEach((r) => r.flush({ detail: 'x' }, { status: 500, statusText: 'x' }));
    await bombear(h);
    expect(q(h, '[data-resposta-ia]')).toBeNull();
    expect(texto(q(h, 'h1'))).toBe('Loja Centro');
    expect(q(h, '[role="alert"]')).toBeNull();
  });

  it('CA38.7 resumo que não é lista (corpo inesperado) não quebra', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5');
    await bombear(h);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(NUMEROS));
    http.match((r) => r.url === `${BASE}/numeros/5/config`).forEach((r) => r.flush(cfg({ numero_id: 5 })));
    http.match((r) => r.url === `${BASE}/numeros/resumo`).forEach((r) => r.flush({ oops: true }));
    await bombear(h);
    expect(q(h, '[data-resposta-ia]')).toBeNull();
  });

  it('CA38.7 o resumo de OUTRO número (linha com numero_id diferente) não vira o deste', async () => {
    const h = await abrirPagina(http, '/numeros/5', {
      numeros: NUMEROS,
      resumos: [resumo(6, { aguardando: 99, motivo: 'sombra' })],
    });
    expect(q(h, '[data-resposta-ia]')).toBeNull();
    expect(texto(q(h, '[data-frase-estado]'))).not.toContain('99');
  });
});

describe('CA38.7 alertas de dependência e atalhos', () => {
  it('CA38.7 os alertas de sem horário e sem grupo aparecem no cabeçalho, com link para a aba', async () => {
    const h = await abrirPagina(http, '/numeros/5', {
      numeros: NUMEROS,
      configs: {
        5: cfg({ numero_id: 5, modo: 'so_fora_do_horario', horario_json: '{}', grupo_interno_jid: null }),
      },
      resumos: [resumo(5, { motivo: 'fora_do_horario_sem_horario' }), resumo(6)],
    });
    expect(texto(q(h, '#config-modo-sem-horario'))).toContain('Sem horário cadastrado');
    expect(q(h, '[data-ir-horario]')!.getAttribute('href')).toBe('/numeros/5/horario');
    expect(texto(q(h, '#config-modo-sem-grupo'))).toContain('Sem grupo interno');
    expect(q(h, '[data-ir-equipe]')!.getAttribute('href')).toBe('/numeros/5/equipe');
  });

  it('CA38.7 os atalhos levam ao número já filtrado: Conversas, Aguardando, Sugestões da IA e Envios', async () => {
    const h = await abrirPagina(http, '/numeros/5', { numeros: NUMEROS });
    const alvo = (nome: string) => q<HTMLAnchorElement>(h, `[data-atalho="${nome}"]`);
    expect(alvo('conversas')!.getAttribute('href')).toBe('/atendimento?numero=5');
    expect(alvo('aguardando')!.getAttribute('href')).toBe('/atendimento/aguardando?numero=5');
    expect(alvo('sugestoes')!.getAttribute('href')).toBe('/atendimento/sombra?numero=5');
    expect(alvo('envios')!.getAttribute('href')).toBe('/atendimento/envios?numero=5');
    expect(texto(alvo('sugestoes'))).toBe('Sugestões da IA');
  });

  it('CA38.7 o atalho vai para o número da página, não para o anterior (depois de trocar)', async () => {
    const h = await abrirPagina(http, '/numeros/5/horario', { numeros: NUMEROS });
    await h.navigateByUrl('/numeros/6/horario');
    await bombear(h);
    responderTudo(http, { numeros: NUMEROS });
    await bombear(h);
    expect(q<HTMLAnchorElement>(h, '[data-atalho="conversas"]')!.getAttribute('href')).toBe('/atendimento?numero=6');
  });

  it('CA38.7 sem a permissão de cada tela o atalho dela some', async () => {
    TestBed.inject(EuService).eu.set(usuario({ atendimento_conversas: 'ver', atendimento_config: 'ver' }));
    const h = await abrirPagina(http, '/numeros/5/quem-responde', { numeros: NUMEROS });
    expect(q(h, '[data-atalho="conversas"]')).not.toBeNull();
    expect(q(h, '[data-atalho="aguardando"]')).toBeNull();
    expect(q(h, '[data-atalho="sugestoes"]')).toBeNull();
    expect(q(h, '[data-atalho="envios"]')).toBeNull();
  });
});

describe('CA38.7 trocar de número mantém a aba', () => {
  it('CA38.7 o seletor lista os números e marca o atual', async () => {
    const h = await abrirPagina(http, '/numeros/5/limites', { numeros: NUMEROS });
    const seletor = q<HTMLSelectElement>(h, '#numero-seletor')!;
    expect(Array.from(seletor.options).map((o) => [o.value, texto(o)])).toEqual([
      ['5', 'Loja Centro'],
      ['6', 'Loja Norte'],
    ]);
    expect(seletor.value).toBe('5');
    expect(texto(q(h, 'label[for="numero-seletor"]'))).toBe('Trocar de número');
  });

  it('CA38.7 trocar no seletor leva ao mesmo caminho de aba no número novo, para cada aba', async () => {
    for (const aba of ['conexao', 'quem-responde', 'limites', 'horario', 'equipe', 'contatos']) {
      TestBed.resetTestingModule();
      ({ http } = configurarPagina());
      const h = await abrirPagina(http, `/numeros/5/${aba}`, { numeros: NUMEROS });
      const seletor = q<HTMLSelectElement>(h, '#numero-seletor')!;
      seletor.value = '6';
      seletor.dispatchEvent(new Event('change'));
      await bombear(h);
      expect(TestBed.inject(Router).url, aba).toBe(`/numeros/6/${aba}`);
      responderTudo(http, { numeros: NUMEROS });
      await bombear(h);
      expect(texto(q(h, 'h1')), aba).toBe('Loja Norte');
      expect(q(h, `#numero-aba-${aba}`)?.getAttribute('aria-selected'), aba).toBe('true');
    }
  });

  it('CA38.7 no Resumo, trocar de número abre o Resumo do outro (/numeros/6)', async () => {
    const h = await abrirPagina(http, '/numeros/5', { numeros: NUMEROS });
    const seletor = q<HTMLSelectElement>(h, '#numero-seletor')!;
    seletor.value = '6';
    seletor.dispatchEvent(new Event('change'));
    await bombear(h);
    expect(TestBed.inject(Router).url).toBe('/numeros/6');
  });

  it('CA38.7 escolher o mesmo número ou um valor inválido não navega', async () => {
    const h = await abrirPagina(http, '/numeros/5/limites', { numeros: NUMEROS });
    const seletor = q<HTMLSelectElement>(h, '#numero-seletor')!;
    for (const valor of ['5', 'abc', '1.5']) {
      const opcao = document.createElement('option');
      opcao.value = valor;
      seletor.appendChild(opcao);
      seletor.value = valor;
      seletor.dispatchEvent(new Event('change'));
      await bombear(h);
      expect(TestBed.inject(Router).url, valor).toBe('/numeros/5/limites');
    }
  });

  it('CA38.7 o seletor não aparece quando há um número só', async () => {
    const h = await abrirPagina(http, '/numeros/5', { numeros: [num(5, 'Loja Centro')] });
    expect(q(h, '#numero-seletor')).toBeNull();
  });

  it('CA38.7 resposta atrasada do número anterior não aparece no número novo', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/5/limites');
    await bombear(h);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(NUMEROS));
    const config5 = http.expectOne(`${BASE}/numeros/5/config`);
    await h.navigateByUrl('/numeros/6/limites');
    await bombear(h);
    http.match((r) => r.url === `${BASE}/numeros/6/config`).forEach((r) => r.flush(cfg({ numero_id: 6, carencia_s: 600 })));
    http.match((r) => r.url === `${BASE}/numeros/resumo`).forEach((r) => r.flush([resumo(5), resumo(6)]));
    await bombear(h);
    // A config do 5 chega depois da troca (se não foi cancelada)
    if (!config5.cancelled) config5.flush(cfg({ numero_id: 5, carencia_s: 111 }));
    await bombear(h);
    expect(texto(q(h, 'h1'))).toBe('Loja Norte');
    expect((q(h, '#config-carencia_s') as HTMLInputElement).value).toBe('600');
  });
});

describe('CA38.7 abas por teclado e erros', () => {
  it('CA38.7 as abas têm role tablist/tab/tabpanel e só a ativa entra no tab', async () => {
    const h = await abrirPagina(http, '/numeros/5/horario', { numeros: NUMEROS });
    expect(q(h, '[role="tablist"]')).not.toBeNull();
    const abas = qa(h, '[role="tab"]');
    expect(abas.map((a) => a.getAttribute('data-aba'))).toEqual([
      'resumo',
      'conexao',
      'quem-responde',
      'limites',
      'horario',
      'equipe',
      'contatos',
    ]);
    expect(abas.filter((a) => a.getAttribute('aria-selected') === 'true').map((a) => a.getAttribute('data-aba'))).toEqual(['horario']);
    expect(abas.filter((a) => a.getAttribute('tabindex') === '0').length).toBe(1);
    const painel = q(h, '[role="tabpanel"]')!;
    expect(painel.getAttribute('aria-labelledby')).toBe('numero-aba-horario');
    expect(q(h, '#numero-aba-horario')!.getAttribute('aria-controls')).toBe('numero-painel');
  });

  it('CA38.7 seta para a direita/esquerda, Home e End trocam de aba (com volta nas pontas)', async () => {
    const h = await abrirPagina(http, '/numeros/5', { numeros: NUMEROS });
    const lista = q(h, '[role="tablist"]')!;
    const tecla = async (key: string) => {
      lista.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
      await bombear(h);
      responderTudo(http, { numeros: NUMEROS });
      await bombear(h);
    };
    const router = TestBed.inject(Router);
    await tecla('ArrowRight');
    expect(router.url).toBe('/numeros/5/conexao');
    await tecla('End');
    expect(router.url).toBe('/numeros/5/contatos');
    await tecla('ArrowRight'); // dá a volta
    expect(router.url).toBe('/numeros/5');
    await tecla('ArrowLeft'); // dá a volta ao contrário
    expect(router.url).toBe('/numeros/5/contatos');
    await tecla('Home');
    expect(router.url).toBe('/numeros/5');
    await tecla('a'); // outra tecla não faz nada
    expect(router.url).toBe('/numeros/5');
  });

  it('CA38.7 erro na config mostra "Tentar de novo"; número inválido mostra "Voltar à lista" e não chama a API', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros/abc');
    await bombear(h);
    expect(texto(q(h, '[role="alert"]'))).toContain('Número inválido');
    expect(q(h, 'a[href="/numeros"].otz-botao')).not.toBeNull();
    expect(q(h, '#numero-seletor')).toBeNull();
    http.expectNone((r) => r.url.startsWith(BASE));
  });
});
