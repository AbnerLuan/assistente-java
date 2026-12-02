// Spec AG6, DG6.8 no front: Agenda › Lista de espera (entradas por serviço, "ofertado ... vale até ...", incluir por nome e telefone, tirar da lista e o indicador de recuperados).
import { TestBed } from '@angular/core/testing';
import { EsperaDaAgendaPage } from './espera.page';
import { EntradaDaEspera, ListaDeEsperaOut, horaDaOferta } from './agenda.tipos';
import { BASE, calendario, estabilizar, limparJanelas, preparar, simularDialogo, texto } from '../../test/ag3';

function escolherContatoNovo(el: HTMLElement): void {
  el.querySelector<HTMLInputElement>('[data-contato="novo"]')?.click();
}

function entrada(parte: Partial<EntradaDaEspera> = {}): EntradaDaEspera {
  return {
    id: 1,
    conversa_id: 5,
    contato: 'Ana',
    servico_id: 10,
    servico: 'Limpeza de pele',
    recurso_id: null,
    recurso: null,
    preferencia: 'às quintas, à tarde',
    dias: ['qui'],
    periodos: ['tarde'],
    situacao: 'ativa',
    ofertado_inicio: null,
    ofertado_ate: null,
    valido_ate: '2027-01-10',
    origem: 'ia',
    criado_em: '2026-12-10T09:00:00-04:00',
    ...parte,
  };
}

const LISTA: ListaDeEsperaOut = {
  ligada: true,
  recuperados: 3,
  dias_do_indicador: 30,
  entradas: [
    entrada(),
    entrada({ id: 2, contato: 'Bia', preferencia: '', dias: [], periodos: [], situacao: 'ofertada', ofertado_inicio: '2026-12-17T15:00:00-04:00', ofertado_ate: '2026-12-10T14:30:00-04:00' }),
    entrada({ id: 3, contato: 'Caio', servico_id: 11, servico: 'Massagem' }),
  ],
};

let restaurar: () => void;
beforeEach(() => (restaurar = simularDialogo()));
afterEach(() => {
  limparJanelas();
  restaurar();
});

async function abrir(lista: ListaDeEsperaOut = LISTA) {
  const { http, confirmacao } = preparar();
  const fixture = TestBed.createComponent(EsperaDaAgendaPage);
  fixture.detectChanges();
  http.expectOne(`${BASE}/espera`).flush(lista);
  http.expectOne(BASE).flush(calendario());
  await estabilizar(fixture, 3);
  return { http, confirmacao, fixture, el: fixture.nativeElement as HTMLElement };
}

describe('Agenda: lista de espera (DG6.8)', () => {
  it('a hora da oferta sai do ISO sem converter o fuso', () => {
    expect(horaDaOferta('2026-12-17T15:00:00-04:00')).toBe('17/12 às 15:00');
    expect(horaDaOferta(null)).toBe('');
  });

  it('agrupa por serviço e mostra a preferência, a oferta em aberto e o indicador', async () => {
    const { el } = await abrir();
    expect(el.querySelector('[data-recuperados]')!.textContent).toContain('3');
    const grupos = Array.from(el.querySelectorAll('[data-servico]')).map((g) => g.getAttribute('data-servico'));
    expect(grupos).toEqual(['Limpeza de pele', 'Massagem']);
    const linhas = Array.from(el.querySelectorAll('[data-entrada]')).map((l) => texto(l as HTMLElement));
    expect(linhas[0]).toContain('Ana');
    expect(linhas[0]).toContain('às quintas, à tarde');
    expect(linhas[0]).toContain('Esperando');
    expect(linhas[1]).toContain('qualquer horário');
    expect(linhas[1]).toContain('Ofertado 17/12 às 15:00, vale até 14:30');
  });

  it('sem entradas mostra o vazio', async () => {
    const { el } = await abrir({ ...LISTA, entradas: [] });
    expect(el.querySelector('[data-vazio]')).toBeTruthy();
  });

  it('com a lista desligada avisa e não oferece o formulário', async () => {
    const { el } = await abrir({ ligada: false, recuperados: 0, dias_do_indicador: 30, entradas: [] });
    expect(el.querySelector('[data-desligada]')).toBeTruthy();
    expect(el.querySelector('[data-incluir]')).toBeNull();
  });

  it('incluir manda serviço, nome, telefone e a preferência, e recarrega', async () => {
    const { http, fixture, el } = await abrir();
    escolherContatoNovo(el);
    await estabilizar(fixture, 2);
    const campo = (id: string) => el.querySelector<HTMLInputElement>(`#${id}`)!;
    const servico = el.querySelector<HTMLSelectElement>('#esp-servico')!;
    servico.value = String(calendario().servicos[0].id);
    servico.dispatchEvent(new Event('change'));
    campo('esp-nome').value = 'Dora';
    campo('esp-nome').dispatchEvent(new Event('input'));
    campo('esp-telefone').value = '11988887777';
    campo('esp-telefone').dispatchEvent(new Event('input'));
    expect(campo('esp-telefone').value).toBe('(11) 98888-7777');
    el.querySelector<HTMLInputElement>('[data-dia="qui"]')!.click();
    el.querySelector<HTMLInputElement>('[data-periodo="tarde"]')!.click();
    el.querySelector<HTMLFormElement>('[data-incluir]')!.dispatchEvent(new Event('submit'));
    await estabilizar(fixture, 2);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/espera`);
    expect(req.request.body).toEqual({ servico_id: calendario().servicos[0].id, nome: 'Dora', telefone: '5511988887777', dias: ['qui'], periodos: ['tarde'] });
    req.flush(entrada({ id: 9, contato: 'Dora' }), { status: 201, statusText: 'Created' });
    await estabilizar(fixture, 2);
    http.expectOne(`${BASE}/espera`).flush(LISTA);
    http.expectOne(BASE).flush(calendario());
    await estabilizar(fixture, 3);
    expect(el.querySelector('[data-aviso="espera"]')!.textContent).toContain('incluída');
  });

  it('o 409 de quem já espera mostra o texto do servidor', async () => {
    const { http, fixture, el } = await abrir();
    escolherContatoNovo(el);
    await estabilizar(fixture, 2);
    const servico = el.querySelector<HTMLSelectElement>('#esp-servico')!;
    servico.value = String(calendario().servicos[0].id);
    servico.dispatchEvent(new Event('change'));
    for (const [id, valor] of [['esp-nome', 'Ana'], ['esp-telefone', '11988887777']]) {
      const c = el.querySelector<HTMLInputElement>(`#${id}`)!;
      c.value = valor;
      c.dispatchEvent(new Event('input'));
    }
    el.querySelector<HTMLFormElement>('[data-incluir]')!.dispatchEvent(new Event('submit'));
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.method === 'POST').flush({ detail: 'Essa pessoa já está na lista de espera deste serviço.', codigo: 'ja_na_lista' }, { status: 409, statusText: 'x' });
    await estabilizar(fixture, 3);
    expect(el.querySelector('[data-erro="espera"]')!.textContent).toContain('já está na lista');
  });

  it('tirar da lista pergunta antes e chama o DELETE', async () => {
    const { http, confirmacao, fixture, el } = await abrir();
    confirmacao.resposta = true;
    el.querySelector<HTMLButtonElement>('[data-entrada] [data-tirar]')!.click();
    await estabilizar(fixture, 2);
    const req = http.expectOne((r) => r.method === 'DELETE');
    expect(req.request.url).toBe(`${BASE}/espera/1`);
    req.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(fixture, 2);
    http.expectOne(`${BASE}/espera`).flush({ ...LISTA, entradas: [] });
    http.expectOne(BASE).flush(calendario());
    await estabilizar(fixture, 3);
    expect(el.querySelector('[data-aviso="espera"]')!.textContent).toContain('tirada');
  });

  it('o 404 mostra a página não encontrada', async () => {
    const { http } = preparar();
    const fixture = TestBed.createComponent(EsperaDaAgendaPage);
    fixture.detectChanges();
    http.expectOne(`${BASE}/espera`).flush({ detail: 'Not Found' }, { status: 404, statusText: 'erro' });
    http.expectOne(BASE).flush(calendario());
    await estabilizar(fixture, 3);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-voltar]')).toBeNull();
  });

  it('a tabela fica dentro da rolagem do cartão (a 360 px o botão continua alcançável)', async () => {
    const { el } = await abrir();
    const tabela = el.querySelector('[data-servico] table.otz-tabela')!;
    expect(tabela.parentElement!.classList.contains('otz-tabela-rolagem')).toBe(true);
  });

  it('o 409 e o 404 ao tirar continuam na tela depois de reler a lista, com texto próprio', async () => {
    for (const [status, esperado] of [
      [409, 'Essa pessoa já aceitou o horário oferecido; o compromisso está marcado.'],
      [404, 'Essa pessoa não está mais na lista.'],
    ] as const) {
      const { http, confirmacao, fixture, el } = await abrir();
      confirmacao.resposta = true;
      el.querySelector<HTMLButtonElement>('[data-entrada] [data-tirar]')!.click();
      await estabilizar(fixture, 2);
      http.expectOne((r) => r.method === 'DELETE').flush({ detail: 'Not Found' }, { status, statusText: 'x' });
      await estabilizar(fixture, 2);
      http.expectOne(`${BASE}/espera`).flush(LISTA);
      http.expectOne(BASE).flush(calendario());
      await estabilizar(fixture, 3);
      expect(el.querySelector('[data-erro="espera"]')!.textContent).toContain(esperado);
      expect(el.textContent).not.toContain('Not Found');
      limparJanelas();
    }
  });

  it('os textos da pergunta de tirar: ofertada e esperando', async () => {
    const { confirmacao, fixture, el } = await abrir();
    confirmacao.resposta = false;
    const botoes = el.querySelectorAll<HTMLButtonElement>('[data-entrada] [data-tirar]');
    botoes[1].click();
    await estabilizar(fixture, 2);
    expect(JSON.stringify(confirmacao.perguntas.at(-1))).toContain('Bia já recebeu a oferta de um horário. Se tirar, o horário volta a ficar livre.');
    botoes[0].click();
    await estabilizar(fixture, 2);
    expect(JSON.stringify(confirmacao.perguntas.at(-1))).toContain('Ana não receberá mais ofertas.');
  });

  it('o 422 em formato de lista aparece no campo certo, com aria-describedby', async () => {
    const { http, fixture, el } = await abrir();
    escolherContatoNovo(el);
    await estabilizar(fixture, 2);
    const servico = el.querySelector<HTMLSelectElement>('#esp-servico')!;
    servico.value = String(calendario().servicos[0].id);
    servico.dispatchEvent(new Event('change'));
    for (const [id, valor] of [['esp-nome', 'Ana'], ['esp-telefone', '11988887777']]) {
      const c = el.querySelector<HTMLInputElement>(`#${id}`)!;
      c.value = valor;
      c.dispatchEvent(new Event('input'));
    }
    el.querySelector<HTMLFormElement>('[data-incluir]')!.dispatchEvent(new Event('submit'));
    await estabilizar(fixture, 2);
    http.expectOne((r) => r.method === 'POST').flush({ detail: [{ loc: ['body', 'telefone'], msg: 'informe de 8 a 20 dígitos, ou deixe em branco' }] }, { status: 422, statusText: 'x' });
    await estabilizar(fixture, 3);
    const erroDoCampo = el.querySelector('[data-erro-campo][data-erro="telefone"]')!;
    expect(erroDoCampo.textContent).toContain('8 a 20 dígitos');
    const campo = el.querySelector('#esp-telefone')!;
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    expect(campo.getAttribute('aria-describedby')).toBe(erroDoCampo.id);
  });

  it('o telefone com dígitos de menos é recusado no navegador, sem chamar o servidor', async () => {
    const { http, fixture, el } = await abrir();
    escolherContatoNovo(el);
    await estabilizar(fixture, 2);
    const servico = el.querySelector<HTMLSelectElement>('#esp-servico')!;
    servico.value = String(calendario().servicos[0].id);
    servico.dispatchEvent(new Event('change'));
    for (const [id, valor] of [['esp-nome', 'Ana'], ['esp-telefone', '123']]) {
      const c = el.querySelector<HTMLInputElement>(`#${id}`)!;
      c.value = valor;
      c.dispatchEvent(new Event('input'));
    }
    el.querySelector<HTMLFormElement>('[data-incluir]')!.dispatchEvent(new Event('submit'));
    await estabilizar(fixture, 2);
    http.expectNone((r) => r.method === 'POST');
    expect(el.querySelector('[data-erro="telefone"]')).toBeTruthy();
  });

  it('o profissional só lista quem faz o serviço, e vai no corpo; o contato vem da busca da conversa', async () => {
    const { http, fixture, el } = await abrir();
    const servico = el.querySelector<HTMLSelectElement>('#esp-servico')!;
    servico.value = '11';
    servico.dispatchEvent(new Event('change'));
    await estabilizar(fixture, 2);
    const nomes = Array.from(el.querySelectorAll('#esp-recurso option')).map((o) => o.textContent!.trim());
    expect(nomes).toEqual(['Qualquer um', 'Carla']);
    servico.value = '10';
    servico.dispatchEvent(new Event('change'));
    await estabilizar(fixture, 2);
    expect(Array.from(el.querySelectorAll('#esp-recurso option')).map((o) => o.textContent!.trim())).toEqual(['Qualquer um', 'Carla', 'Davi']);
    const recurso = el.querySelector<HTMLSelectElement>('#esp-recurso')!;
    recurso.value = '2';
    recurso.dispatchEvent(new Event('change'));
    const busca = el.querySelector<HTMLInputElement>('#esp-busca')!;
    busca.value = 'Ana';
    busca.dispatchEvent(new Event('input'));
    await estabilizar(fixture, 3);
    http.expectOne((r) => r.url.startsWith('/api/atendimento/conversas')).flush([{ conversa_id: 5, nome: 'Ana', jid: '5511988887777@s.whatsapp.net' }]);
    await estabilizar(fixture, 3);
    el.querySelector<HTMLButtonElement>('[data-conversa-resultado]')!.click();
    await estabilizar(fixture, 2);
    el.querySelector<HTMLFormElement>('[data-incluir]')!.dispatchEvent(new Event('submit'));
    await estabilizar(fixture, 2);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/espera`);
    expect(req.request.body).toEqual({ servico_id: 10, recurso_id: 2, conversa_id: 5, dias: [], periodos: [] });
  });

  it('mostra o profissional da entrada na tabela', async () => {
    const { el } = await abrir({ ...LISTA, entradas: [entrada({ recurso_id: 1, recurso: 'Carla' })] });
    expect(el.querySelector('[data-profissional]')!.textContent).toContain('com Carla');
  });

  it('com a lista desligada: link para Configurar, sem o indicador e sem o "ninguém na lista"', async () => {
    const { el } = await abrir({ ligada: false, recuperados: 0, dias_do_indicador: 30, entradas: [] });
    expect(el.querySelector('[data-ligar]')!.getAttribute('href')).toBe('/cliente/agenda/configurar');
    expect(el.querySelector('[data-recuperados]')).toBeNull();
    expect(el.querySelector('[data-vazio]')).toBeNull();
  });
});
