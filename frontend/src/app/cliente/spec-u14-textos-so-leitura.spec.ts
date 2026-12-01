// Spec U14: o bloco só leitura de instruções e base e o destino do botão "Editar em Configurar a IA" em cada contexto. Dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { CONTEXTO_DA_FICHA, ContextoDaFicha } from '../atendimento/contexto-da-ficha';
import { VerComoService } from '../equipe/ver-como.service';
import { PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { TextosDaIaSoLeitura } from './textos-da-ia-so-leitura';

@Component({ imports: [TextosDaIaSoLeitura], template: '<app-textos-da-ia-so-leitura [instrucoes]="instrucoes" [base]="base" />' })
class Hospedeiro {
  instrucoes = 'Fale com carinho.';
  base = '## Serviços e preços\nLimpeza R$ 150\n\n## Formas de pagamento\nPix';
}

function montar(opcoes: { modo: 'cliente' | 'operacao'; verComo?: boolean; fichaDoCliente?: number }): ComponentFixture<Hospedeiro> {
  const providers: unknown[] = [provideRouter([]), provideHttpClient(), provideHttpClientTesting()];
  if (opcoes.fichaDoCliente !== undefined) {
    const ficha = { clienteId: signal<number | null>(opcoes.fichaDoCliente) } as unknown as ContextoDaFicha;
    providers.push({ provide: CONTEXTO_DA_FICHA, useValue: ficha });
  }
  TestBed.configureTestingModule({ providers: providers as never[] });
  const painel = TestBed.inject(PainelDoClienteService);
  painel.painel.set({ modo: opcoes.modo, ver_como: opcoes.verComo ? { modo: 'editar' } : null } as unknown as PainelDoCliente);
  const f = TestBed.createComponent(Hospedeiro);
  f.detectChanges();
  return f;
}

const botao = (f: ComponentFixture<Hospedeiro>) => (f.nativeElement as HTMLElement).querySelector<HTMLElement>('[data-editar-no-configurar]')!;

describe('Textos da IA só leitura (U14)', () => {
  it('CAU5.14.1 mostra as instruções e a base montadas por seção, na ordem do Configurar a IA', () => {
    const f = montar({ modo: 'cliente' });
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-texto="instrucoes"]')?.textContent?.trim()).toBe('Fale com carinho.');
    expect(Array.from(el.querySelectorAll('[data-secao]')).map((e) => e.getAttribute('data-secao'))).toEqual(['servicos', 'pagamento']);
    expect(el.querySelector('textarea')).toBeNull();
  });

  it('CAU5.14.1 painel do cliente: o botão leva a /cliente/configurar', () => {
    const b = botao(montar({ modo: 'cliente' }));
    expect(b.tagName).toBe('A');
    expect(b.getAttribute('href')).toBe('/cliente/configurar');
  });

  it('CAU5.14.1 "Ver como" (painel do cliente com a faixa de acesso): o mesmo destino', () => {
    const b = botao(montar({ modo: 'cliente', verComo: true }));
    expect(b.getAttribute('href')).toBe('/cliente/configurar');
  });

  it('CAU5.14.1 equipe com a ficha aberta: o botão abre o "Ver como" do cliente na tela Configurar', () => {
    const f = montar({ modo: 'operacao', fichaDoCliente: 7 });
    const abrir = vi.spyOn(TestBed.inject(VerComoService), 'abrir').mockImplementation(() => undefined);
    const b = botao(f);
    expect(b.tagName).toBe('BUTTON');
    b.click();
    expect(abrir).toHaveBeenCalledWith(7, 'configurar');
  });

  it('CAU5.14.1 equipe sem ficha: o botão leva à lista de Clientes, onde está o "Ver como"', () => {
    const b = botao(montar({ modo: 'operacao' }));
    expect(b.tagName).toBe('A');
    expect(b.getAttribute('href')).toBe('/equipe/clientes');
  });
});
