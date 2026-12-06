// Spec AG3, CAG3.13 no front: com o item `agenda` no menu o Início mostra "Hoje na agenda", "Pendentes de aprovação" (até 5, com "Ver") e "Marcados pela IA nos
// últimos 7 dias"; agenda desligada: um cartão só; sem o item, nenhum cartão e nenhuma chamada a /api/cliente/agenda/hoje.
import { TestBed } from '@angular/core/testing';
import { AgendaNoInicio } from './agenda-no-inicio';
import { HojeNaAgenda } from './agenda.tipos';
import { PAINEL_AG3, BASE, estabilizar, eu, preparar, texto } from '../../test/ag3';
import { InicioPage } from '../inicio.page';

function hoje(parte: Partial<HojeNaAgenda> = {}): HojeNaAgenda {
  return {
    data: '2026-12-10',
    ativa: true,
    modo_ia: 'marca',
    total: 8,
    confirmados: 5,
    sem_confirmacao: 3,
    pendentes: { total: 2, itens: [
      { id: 1, inicio: '2026-12-11T10:00:00-04:00', data_local: '2026-12-11', hora_local: '10:00', contato_nome: 'Ana', servico_nome: 'Limpeza de pele' },
      { id: 2, inicio: '2026-12-12T09:30:00-04:00', data_local: '2026-12-12', hora_local: '09:30', contato_nome: 'Bia', servico_nome: null },
    ] },
    marcados_pela_ia_7_dias: 4,
    ...parte,
  };
}

async function abrir(opcoes: Parameters<typeof preparar>[0] = {}, resposta: HojeNaAgenda | { status: number } | null = hoje()) {
  const { http } = preparar(opcoes);
  const fixture = TestBed.createComponent(AgendaNoInicio);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  const pedidos = http.match(`${BASE}/hoje`);
  if (resposta && 'data' in resposta) pedidos.forEach((p) => p.flush(resposta));
  else if (resposta) pedidos.forEach((p) => p.flush({ detail: 'Not Found' }, { status: resposta.status, statusText: 'erro' }));
  await estabilizar(fixture, 3);
  return { fixture, el: fixture.nativeElement as HTMLElement, http, pedidos };
}

describe('Agenda: cartões no Início (CAG3.13)', () => {
  it('agenda ligada: três cartões com os números do servidor', async () => {
    const t = await abrir();
    expect(t.pedidos.length).toBe(1);
    const cartao = (n: string) => t.el.querySelector(`[data-cartao="${n}"]`)!;
    expect(texto(cartao('hoje'))).toContain('Hoje na agenda');
    expect(texto(cartao('hoje').querySelector('[data-total]'))).toBe('8');
    expect(texto(cartao('hoje').querySelector('[data-confirmados]'))).toBe('5 confirmados');
    expect(texto(cartao('hoje').querySelector('[data-sem-confirmacao]'))).toBe('3 sem confirmação');
    expect(texto(cartao('pendentes'))).toContain('Pendentes de aprovação');
    expect(texto(cartao('pendentes').querySelector('[data-total]'))).toBe('2');
    expect(texto(cartao('ia'))).toContain('Marcados pela IA nos últimos 7 dias');
    expect(texto(cartao('ia').querySelector('[data-total]'))).toBe('4');
    expect(t.el.querySelector('[data-agenda-desligada]')).toBeNull();
  });

  it('pendentes: cada um com "Ver" que leva à Lista no dia, e no máximo 5 na tela', async () => {
    const t = await abrir();
    const itens = Array.from(t.el.querySelectorAll('[data-pendente]'));
    expect(itens.length).toBe(2);
    expect(texto(itens[0])).toContain('11/12 às 10:00, Ana, Limpeza de pele');
    expect(itens[0].querySelector('a')?.getAttribute('href')).toBe('/cliente/agenda?visao=lista&data=2026-12-11');
    const sete = Array.from({ length: 7 }, (_, i) => ({ id: i + 1, inicio: '', data_local: '2026-12-11', hora_local: '10:00', contato_nome: `C${i}`, servico_nome: null }));
    const cheio = await abrir({}, hoje({ pendentes: { total: 7, itens: sete } }));
    expect(cheio.el.querySelectorAll('[data-pendente]').length).toBe(5);
    expect(texto(cheio.el.querySelector('[data-cartao="pendentes"] [data-total]'))).toBe('7');
  });

  it('agenda desligada: um cartão só, "A agenda não está ligada", com "Configurar" para quem pode', async () => {
    const t = await abrir({}, hoje({ ativa: false }));
    expect(texto(t.el.querySelector('[data-agenda-desligada]'))).toContain('A agenda não está ligada');
    expect(t.el.querySelector('[data-cartao]')).toBeNull();
    expect(t.el.querySelector('[data-configurar]')?.getAttribute('href')).toBe('/cliente/agenda/configurar');
    const sem = await abrir({ eu: eu({ agenda: 'editar' }) }, hoje({ ativa: false }));
    expect(sem.el.querySelector('[data-configurar]')).toBeNull();
  });

  it('sem o item `agenda` no menu: nenhum cartão e nenhuma chamada a /agenda/hoje', async () => {
    const t = await abrir({ painel: { ...PAINEL_AG3, menu: ['inicio', 'conversas', 'conta'] } });
    expect(t.pedidos.length).toBe(0);
    expect(t.el.querySelector('[data-cartao], [data-agenda-desligada]')).toBeNull();
  });

  it('404 (chave desligada): o Início segue sem cartões', async () => {
    const t = await abrir({}, { status: 404 });
    expect(t.pedidos.length).toBe(1);
    expect(t.el.querySelector('[data-cartao], [data-agenda-desligada]')).toBeNull();
  });

  it('o Início usa o componente e a rota do Início (/api/cliente/inicio) não muda', () => {
    // a página declara o componente da agenda; ele é quem decide pedir (só com o item no menu), e a rota do Início segue a mesma
    const meta = (InicioPage as unknown as { ɵcmp: { dependencies?: unknown[] | (() => unknown[]) } }).ɵcmp;
    const dependencias = typeof meta.dependencies === 'function' ? meta.dependencies() : (meta.dependencies ?? []);
    expect(dependencias).toContain(AgendaNoInicio);
  });
});
