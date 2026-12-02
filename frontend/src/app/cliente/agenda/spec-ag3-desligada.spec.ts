// Spec AG3, CAG3.16 no front: com a função extra ou a chave geral desligada o servidor responde 404 em tudo da agenda; a página diz "Página não encontrada" sem outra
// chamada, o Início não mostra cartões e o menu não traz o item (o servidor não o manda). Sem chamada da agenda onde o item não existe.
import { TestBed } from '@angular/core/testing';
import { AgendaNoInicio } from './agenda-no-inicio';
import { BASE, PAINEL_AG3, abrirAgenda, estabilizar, preparar, texto } from '../../test/ag3';

async function abrirInicio(painel = PAINEL_AG3, status: number | null = null) {
  const { http } = preparar({ painel });
  const fixture = TestBed.createComponent(AgendaNoInicio);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  const pedidos = http.match(`${BASE}/hoje`);
  if (status !== null) pedidos.forEach((p) => p.flush({ detail: 'Not Found' }, { status, statusText: 'Not Found' }));
  await estabilizar(fixture, 3);
  return { el: fixture.nativeElement as HTMLElement, pedidos };
}

describe('Agenda desligada (CAG3.16)', () => {
  it('404 no calendário: "Página não encontrada", sem botões e sem ler compromissos', async () => {
    const t = await abrirAgenda({ calendario: { status: 404 } });
    expect(t.el.querySelector('[data-nao-encontrada]')).toBeTruthy();
    expect(texto(t.el)).toContain('Página não encontrada');
    expect(t.el.querySelector('[data-marcar], [data-bloquear]')).toBeNull();
    expect(t.http.match((r) => r.url.includes('/compromissos') || r.url.includes('/bloqueios')).length).toBe(0);
  });

  it('o Início com 404 em /agenda/hoje fica sem cartões', async () => {
    const t = await abrirInicio(PAINEL_AG3, 404);
    expect(t.pedidos.length).toBe(1);
    expect(t.el.querySelector('[data-cartao], [data-agenda-desligada]')).toBeNull();
  });

  it('sem o item `agenda` no menu o Início nem chama a agenda', async () => {
    const t = await abrirInicio({ ...PAINEL_AG3, menu: ['inicio', 'conversas', 'conta'] });
    expect(t.pedidos.length).toBe(0);
    expect(t.el.querySelector('[data-cartao], [data-agenda-desligada]')).toBeNull();
  });
});
