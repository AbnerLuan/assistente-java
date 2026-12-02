// Spec AG6, DG6.8 no front: Agenda › Lista de espera (entradas por serviço, "ofertado ... vale até ...", incluir por nome e telefone, tirar da lista e o indicador de recuperados).
import { TestBed } from '@angular/core/testing';
import { EsperaDaAgendaPage } from './espera.page';
import { EntradaDaEspera, ListaDeEsperaOut, horaDaOferta } from './agenda.tipos';
import { BASE, calendario, estabilizar, limparJanelas, preparar, simularDialogo, texto } from '../../test/ag3';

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
    const campo = (id: string) => el.querySelector<HTMLInputElement>(`#${id}`)!;
    const servico = el.querySelector<HTMLSelectElement>('#esp-servico')!;
    servico.value = String(calendario().servicos[0].id);
    servico.dispatchEvent(new Event('change'));
    campo('esp-nome').value = 'Dora';
    campo('esp-nome').dispatchEvent(new Event('input'));
    campo('esp-telefone').value = '11988887777';
    campo('esp-telefone').dispatchEvent(new Event('input'));
    el.querySelector<HTMLInputElement>('[data-dia="qui"]')!.click();
    el.querySelector<HTMLInputElement>('[data-periodo="tarde"]')!.click();
    el.querySelector<HTMLFormElement>('[data-incluir]')!.dispatchEvent(new Event('submit'));
    await estabilizar(fixture, 2);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/espera`);
    expect(req.request.body).toEqual({ servico_id: calendario().servicos[0].id, nome: 'Dora', telefone: '11988887777', dias: ['qui'], periodos: ['tarde'] });
    req.flush(entrada({ id: 9, contato: 'Dora' }), { status: 201, statusText: 'Created' });
    await estabilizar(fixture, 2);
    http.expectOne(`${BASE}/espera`).flush(LISTA);
    http.expectOne(BASE).flush(calendario());
    await estabilizar(fixture, 3);
    expect(el.querySelector('[data-aviso="espera"]')!.textContent).toContain('incluída');
  });

  it('o 409 de quem já espera mostra o texto do servidor', async () => {
    const { http, fixture, el } = await abrir();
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
});
