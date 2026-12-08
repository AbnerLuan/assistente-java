// Spec X, lote 2 (DXL2.3, CAXL2.2): o cartão "Próximo passo da equipe" mostra as seis etapas da ativação e a equipe marca as duas manuais. API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { EtapaDaAtivacao } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { ProximoPassoDaEquipe, cartaoDoProximoPasso } from './proximo-passo-da-equipe';

@Component({ template: '' })
class Vazio {}

const ETAPAS = (feitas: string[] = ['cadastro_aprovado']): EtapaDaAtivacao[] =>
  (['cadastro_aprovado', 'servicos_conferidos', 'conversa_de_ativacao', 'whatsapp_conectado', 'primeira_semana_acompanhada', 'ia_respondendo'] as const).map((etapa) => ({
    etapa,
    estado: feitas.includes(etapa) ? 'feito' : 'falta',
  }));

let http: HttpTestingController;

async function abrir(ativacao: EtapaDaAtivacao[] | null, passo: 'aplicar_modelo' | 'preencher_servicos' | null = null) {
  TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(ProximoPassoDaEquipe);
  fixture.componentRef.setInput('clienteId', 5);
  fixture.componentRef.setInput('passo', passo);
  fixture.componentRef.setInput('ativacao', ativacao);
  fixture.detectChanges();
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

describe('Próximo passo da equipe com as etapas da ativação', () => {
  it('lista as seis etapas; a dica antiga vira o apoio da etapa dos serviços', async () => {
    const { el, fixture } = await abrir(ETAPAS(), 'preencher_servicos');
    expect(el.querySelectorAll('[data-etapa]').length).toBe(6);
    expect(texto(el.querySelector('[data-passo-titulo]'))).toBe('Preencher "Serviços e preços"');
    expect(texto(el.querySelector('[data-etapa="servicos_conferidos"] [data-apoio-da-etapa]'))).toContain('Abra a configuração da IA do cliente');
    fixture.destroy();
  });

  it('sem passo antigo: só as etapas', async () => {
    const { el, fixture } = await abrir(ETAPAS());
    expect(el.querySelector('[data-passo-titulo]')).toBeNull();
    expect(el.querySelector('[data-etapa]')).not.toBeNull();
    fixture.destroy();
  });

  it('marcar os serviços como feitos chama a rota nova e mostra a lista devolvida', async () => {
    const { el, fixture } = await abrir(ETAPAS());
    (el.querySelector('[data-marcar="servicos-feito"]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/equipe/clientes/5/ativacao/etapas/servicos_conferidos');
    expect(pedido.request.method).toBe('PUT');
    expect(pedido.request.body).toEqual({ estado: 'feito' });
    pedido.flush(ETAPAS(['cadastro_aprovado', 'servicos_conferidos']));
    await estabilizar(fixture);
    expect(el.querySelector('[data-etapa="servicos_conferidos"]')?.getAttribute('data-estado')).toBe('feito');
    expect(el.querySelector('[data-marcar="servicos-falta"]')).not.toBeNull();
    fixture.destroy();
  });

  it('a conversa de ativação vai com data e hora de Brasília (-03:00)', async () => {
    const { el, fixture } = await abrir(ETAPAS());
    const campo = el.querySelector('[data-data-da-conversa]') as HTMLInputElement;
    campo.value = '2026-12-10T14:30';
    campo.dispatchEvent(new Event('input', { bubbles: true }));
    await estabilizar(fixture);
    (el.querySelector('[data-marcar="conversa-marcada"]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/equipe/clientes/5/ativacao/etapas/conversa_de_ativacao');
    expect(pedido.request.body).toEqual({ estado: 'andamento', marcada_para: '2026-12-10T14:30:00-03:00' });
    pedido.flush(ETAPAS(['cadastro_aprovado']).map((e) => (e.etapa === 'conversa_de_ativacao' ? { ...e, estado: 'andamento' as const, marcada_para: '2026-12-10T17:30:00Z' } : e)));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-etapa="conversa_de_ativacao"] [data-apoio-da-etapa]'))).toBe('Marcada para 10/12 às 14:30');
    fixture.destroy();
  });

  it('erro da rota aparece em português e não muda a lista', async () => {
    const { el, fixture } = await abrir(ETAPAS());
    (el.querySelector('[data-marcar="servicos-feito"]') as HTMLButtonElement).click();
    http.expectOne('/api/equipe/clientes/5/ativacao/etapas/servicos_conferidos').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    await estabilizar(fixture);
    expect(el.querySelector('[data-erro-marcacao]')).not.toBeNull();
    expect(el.querySelector('[data-etapa="servicos_conferidos"]')?.getAttribute('data-estado')).toBe('falta');
    fixture.destroy();
  });

  it('o cartão aparece com o passo ou enquanto a ativação não terminou', () => {
    expect(cartaoDoProximoPasso('aplicar_modelo', null)).toBe(true);
    expect(cartaoDoProximoPasso(null, ETAPAS())).toBe(true);
    expect(cartaoDoProximoPasso(null, ETAPAS(['ia_respondendo']))).toBe(false);
    expect(cartaoDoProximoPasso(null, null)).toBe(false);
  });
});
