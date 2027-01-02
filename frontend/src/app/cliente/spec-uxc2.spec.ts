// Spec UXC2 (padrão visual do portal): o que dá para provar sem navegador. Fontes, medidas e cores calculadas estão em e2e/portal-cliente-lote-2.e2e.ts. Casco real, API simulada.
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { lerArquivo } from '../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class Vazio {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const noPortal = () => document.documentElement.hasAttribute('data-portal');

describe('CAUXC2.2: o escopo do padrão é o casco do cliente', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Vazio }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AguardandoService, useClass: AguardandoFalso },
      ],
    });
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL_DE_OPERACAO);
  });

  it('o atributo entra ao criar o casco, antes da primeira pintura, e sai quando ele é destruído', () => {
    expect(noPortal()).toBe(false);
    const fixture = TestBed.createComponent(ShellDoCliente);
    expect(noPortal()).toBe(true);
    fixture.destroy();
    expect(noPortal()).toBe(false);
  });

  it('as regras do portal e os tokens só valem com o atributo, sem tocar na cópia do design system', async () => {
    const semComentarios = async (arquivo: string) => (await lerArquivo(arquivo)).replace(/\/\*[\s\S]*?\*\//g, '');
    for (const arquivo of ['src/styles/dr/portal-tokens.css', 'src/app/cliente/portal.css']) {
      const css = await semComentarios(arquivo);
      // Cada regra começa por um seletor ancorado no atributo (os @media são só o invólucro)
      const seletores = [...css.replace(/@media[^{]*\{/g, '').matchAll(/([^{}]+)\{/g)].map((m) => m[1].trim()).filter(Boolean);
      expect(seletores.length, arquivo).toBeGreaterThan(0);
      for (const seletor of seletores) expect(seletor, arquivo).toMatch(/^(:where\()?:root\[data-portal\]/);
    }
    for (const copia of ['src/styles/otz/tokens.css', 'src/styles/otz/otz.css']) expect(await lerArquivo(copia)).not.toContain('data-portal');
    const estilos = await lerArquivo('src/styles.css');
    expect(estilos).toContain("@import './styles/dr/portal-tokens.css' layer(otz);");
    expect(estilos).toContain("@import './app/cliente/portal.css';");
  });
});
