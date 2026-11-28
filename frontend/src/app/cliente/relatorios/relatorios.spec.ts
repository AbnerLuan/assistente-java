// Spec R, R1 e R2 (lista de relatórios do cliente): os títulos dos marcos e do mensal, o seletor de período da prévia e o item "Relatórios" no menu só quando o servidor o lista.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, texto } from '../../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from '../painel-do-cliente.service';
import { ShellDoCliente } from '../shell-do-cliente';
import { RelatoriosPage, dataLegivel } from './relatorios.page';
import { ItemDoRelatorio } from './relatorios.service';

@Component({ template: '' })
class VazioDaLista {}

const ITENS: ItemDoRelatorio[] = [
  {
    id: 3,
    tipo: 'mensal',
    titulo: 'Relatório de dezembro de 2026',
    desde: '2026-12-10',
    ate: '2026-12-31',
    emitido_em: '2027-01-01T07:00:00-03:00',
  },
  {
    id: 2,
    tipo: 'teste_d10',
    titulo: 'Dia 10 do teste',
    desde: '2026-11-29',
    ate: '2026-12-08',
    emitido_em: '2026-12-09T07:00:00-03:00',
  },
  {
    id: 1,
    tipo: 'teste_d3',
    titulo: 'Dia 3 do teste',
    desde: '2026-11-29',
    ate: '2026-12-01',
    emitido_em: '2026-12-02T07:00:00-03:00',
  },
];

let http: HttpTestingController;

function preparar(menu: string[]): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDaLista }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set({
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
    menu,
  });
}

afterEach(() => localStorage.clear());

describe('Relatórios do cliente: a lista', () => {
  it('lista os emitidos com o título de cada tipo e as datas', async () => {
    preparar(['inicio', 'relatorios', 'conta']);
    const fixture = TestBed.createComponent(RelatoriosPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/cliente/relatorios').flush(ITENS);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const titulos = Array.from(el.querySelectorAll('.relatorios-item__titulo')).map((t) =>
      texto(t),
    );
    expect(titulos).toEqual(['Relatório de dezembro de 2026', 'Dia 10 do teste', 'Dia 3 do teste']);
    expect(texto(el.querySelector('[data-relatorio="1"]'))).toContain('29/11/2026 a 01/12/2026');
    expect(dataLegivel('2026-10-14')).toBe('14/10/2026');
    fixture.destroy();
  });

  it('sem relatório emitido diz que os do teste saem sozinhos', async () => {
    preparar(['relatorios']);
    const fixture = TestBed.createComponent(RelatoriosPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/cliente/relatorios').flush([]);
    await estabilizar(fixture);
    expect(texto((fixture.nativeElement as HTMLElement).querySelector('[data-vazio]'))).toContain(
      'dias 3, 10 e 20',
    );
    fixture.destroy();
  });

  it('o seletor leva as datas para a prévia', async () => {
    preparar(['relatorios']);
    const fixture = TestBed.createComponent(RelatoriosPage);
    const router = TestBed.inject(Router);
    const navegar = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/cliente/relatorios').flush(ITENS);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const desde = el.querySelector('[data-campo="desde"]') as HTMLInputElement;
    desde.value = '2026-10-01';
    desde.dispatchEvent(new Event('input'));
    const ate = el.querySelector('[data-campo="ate"]') as HTMLInputElement;
    ate.value = '2026-10-31';
    ate.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    (el.querySelector('[data-acao="previa"]') as HTMLButtonElement).click();
    expect(navegar).toHaveBeenCalledWith(['/cliente/relatorios/previa'], {
      queryParams: { desde: '2026-10-01', ate: '2026-10-31' },
    });
    fixture.destroy();
  });

  it('o menu traz "Relatórios" só quando o servidor o lista', async () => {
    for (const [menu, esperado] of [
      [['inicio', 'relatorios', 'conta'], true],
      [['inicio', 'conta'], false],
    ] as const) {
      TestBed.resetTestingModule();
      preparar([...menu]);
      const fixture = TestBed.createComponent(ShellDoCliente);
      fixture.detectChanges();
      await estabilizar(fixture);
      http.match(() => true).forEach((r) => !r.cancelled && r.flush({}));
      await estabilizar(fixture);
      // No celular o item fica em "Mais", fora da barra de baixo; no computador, no menu lateral. A largura depende do ambiente.
      const mais = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-item="mais"]',
      ) as HTMLButtonElement | null;
      mais?.click();
      await estabilizar(fixture);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-item="relatorios"]') !== null,
        menu.join(','),
      ).toBe(esperado);
      fixture.destroy();
    }
  });
});
