// Spec UXC1 (portal do cliente, lote 1): o que dá para provar sem navegador. Medidas de tela (menu, lista no celular, botão do período, borda do campo) estão em
// e2e/portal-cliente-lote-1.e2e.ts. Componentes reais, API simulada, dados sintéticos.
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CONTEXTO_DOS_ENVIOS } from '../atendimento/envios/contexto-dos-envios';
import { EnviosListaPage } from '../atendimento/envios/envios-lista.page';
import { MapaCalor } from '../atendimento/indicadores/mapa-calor';
import { BASE, calendario, estabilizar, preparar } from '../test/ag3';
import { usuario } from '../test/spec40';
import { EuService } from '../core/eu.service';
import { EsperaDaAgendaPage } from './agenda/espera.page';
import { FaltasDaAgendaPage } from './agenda/faltas.page';
import { AcoesDoPasso } from './agenda/passo-base';
import { BloqueadosDoNumero } from './bloqueados-do-numero';
import { EquipePage } from './equipe.page';

async function montar<T>(tipo: Type<T>, entradas: Record<string, unknown> = {}) {
  const fixture = TestBed.createComponent(tipo);
  for (const [nome, valor] of Object.entries(entradas)) fixture.componentRef.setInput(nome, valor);
  fixture.detectChanges();
  return { fixture, el: fixture.nativeElement as HTMLElement };
}

const papeis = (tabela: Element) => ({
  tabela: tabela.getAttribute('role'),
  colunas: Array.from(tabela.querySelectorAll('thead th')).every((c) => c.getAttribute('role') === 'columnheader'),
  linhas: Array.from(tabela.querySelectorAll('tr')).every((l) => l.getAttribute('role') === 'row'),
  celulas: Array.from(tabela.querySelectorAll('td')).every((c) => c.getAttribute('role') === 'cell'),
});
const COM_PAPEIS = { tabela: 'table', colunas: true, linhas: true, celulas: true };
const rotulos = (tabela: Element) => Array.from(tabela.querySelector('tbody tr')!.querySelectorAll('td')).map((c) => c.getAttribute('data-rotulo'));

describe('UXC1: tabelas do portal prontas para virar lista no celular', () => {
  it('CAUXC1.2 lista de espera: classe, papéis ARIA e rótulos; a ação não leva rótulo', async () => {
    const { http } = preparar();
    const { fixture, el } = await montar(EsperaDaAgendaPage);
    http.expectOne(`${BASE}/espera`).flush({
      ligada: true, recuperados: 0, dias_do_indicador: 30,
      entradas: [{ id: 1, conversa_id: 5, contato: 'Ana', servico_id: 10, servico: 'Limpeza', recurso_id: null, recurso: null, preferencia: '', dias: [], periodos: [], situacao: 'ativa', ofertado_inicio: null, ofertado_ate: null, valido_ate: '2027-01-10', origem: 'ia', criado_em: '2026-12-10T09:00:00-04:00' }],
    });
    http.expectOne(BASE).flush(calendario());
    await estabilizar(fixture, 3);
    const tabela = el.querySelector('table')!;
    expect(tabela.hasAttribute('data-lista-no-celular')).toBe(true);
    expect(papeis(tabela)).toEqual(COM_PAPEIS);
    expect(rotulos(tabela)).toEqual(['Quer', 'Desde', 'Situação', null]);
  });

  it('CAUXC1.3 e .7 faltas: lista no celular e rolagem com foco e nome', async () => {
    const { http } = preparar();
    const { fixture, el } = await montar(FaltasDaAgendaPage);
    http.expectOne((r) => r.url === `${BASE}/faltas`).flush({
      de: '2026-12-01', ate: '2026-12-10', total: 1, atendidos: 1, faltas: 0, sem_registro: 0, taxa: 0,
      por_servico: [{ servico_id: 1, nome: 'Limpeza', total: 1, atendidos: 1, faltas: 0, sem_registro: 0, taxa: 0 }],
    });
    await estabilizar(fixture, 3);
    const tabela = el.querySelector('[data-por-servico]')!;
    expect(tabela.hasAttribute('data-lista-no-celular')).toBe(true);
    expect(papeis(tabela)).toEqual(COM_PAPEIS);
    expect(rotulos(tabela)).toEqual(['Total', 'Faltas', 'Taxa', 'Sem registro']);
    const rolagem = tabela.parentElement!;
    expect([rolagem.getAttribute('tabindex'), rolagem.getAttribute('role'), !!rolagem.getAttribute('aria-label')]).toEqual(['0', 'region', true]);
  });

  for (const equipe of [false, true]) {
    it(`CAUXC1.3, .7 e .9 bloqueados ${equipe ? 'na equipe: sem lista e sem foco' : 'no cliente: lista e foco'}`, async () => {
      const { http } = preparar();
      TestBed.inject(EuService).eu.set(usuario({ atendimento_bloqueios: 'editar' }, 'ATENDIMENTO'));
      const { fixture, el } = await montar(BloqueadosDoNumero, { numeroId: 1, equipe });
      await estabilizar(fixture, 2);
      http.expectOne('/api/atendimento/numeros/1/bloqueios').flush([{ numero_id: 1, jid: '5511900000001@s.whatsapp.net', motivo: null, criado_em: '2026-12-01T10:00:00' }]);
      await estabilizar(fixture, 2);
      const tabela = el.querySelector('table')!;
      expect(tabela.hasAttribute('data-lista-no-celular')).toBe(!equipe);
      expect(papeis(tabela)).toEqual(COM_PAPEIS);
      expect(tabela.parentElement!.getAttribute('tabindex')).toBe(equipe ? null : '0');
    });
  }

  for (const portal of [true, false]) {
    it(`CAUXC1.3 e .9 envios ${portal ? 'no portal vira lista' : 'na operação continua tabela'}`, async () => {
      // sem o preparar(): o contexto entra antes de o módulo de teste ser montado
      const contexto = { provide: CONTEXTO_DOS_ENVIOS, useValue: { base: '/cliente/envio-em-massa', conversas: '/cliente/conversas', listaNoCelular: true } };
      TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), ...(portal ? [contexto] : [])] });
      const http = TestBed.inject(HttpTestingController);
      const { fixture, el } = await montar(EnviosListaPage);
      http.expectOne('/api/atendimento/envios').flush([{ id: 1, numero_id: 1, numero_apelido: 'Recepção', nome: 'Aviso', estado: 'concluido', total: 1, contagens: {}, criado_em: '2026-12-01T10:00:00', proximo_envio_em: null }]);
      await estabilizar(fixture, 2);
      expect(el.querySelector('table')!.hasAttribute('data-lista-no-celular')).toBe(portal);
      fixture.destroy();
    });

    it(`CAUXC1.8 e .9 mapa de horas ${portal ? 'no portal tem foco, nome e aviso' : 'na operação não muda'}`, async () => {
      preparar();
      const { el } = await montar(MapaCalor, { mapa: [[1]], rotulo: 'Mensagens', rolagemAcessivel: portal });
      const rolagem = el.querySelector('[data-mapa-visual]')!.parentElement!;
      expect(rolagem.getAttribute('tabindex')).toBe(portal ? '0' : null);
      expect(rolagem.getAttribute('role')).toBe(portal ? 'region' : null);
      expect(!!el.querySelector('[data-mapa-dica]')).toBe(portal);
    });
  }
});

describe('UXC1: Salvar da agenda e aria-controls da equipe', () => {
  it('CAUXC1.6 nas abas, Salvar só ativa com mudança', async () => {
    preparar();
    const { fixture, el } = await montar(AcoesDoPasso, { sujo: false });
    const salvar = () => el.querySelector<HTMLButtonElement>('[data-salvar]')!;
    expect(salvar().disabled).toBe(true);
    fixture.componentRef.setInput('sujo', true);
    fixture.detectChanges();
    expect(salvar().disabled).toBe(false);
  });

  it('CAUXC1.6 na ativação guiada, Continuar segue ativo sem mudança', async () => {
    preparar();
    const { el } = await montar(AcoesDoPasso, { guiado: true, sujo: false });
    expect(el.querySelector<HTMLButtonElement>('[data-continuar]')!.disabled).toBe(false);
  });

  it('CAUXC1.7 "Convidar pessoa" não aponta para um painel que não existe', async () => {
    preparar();
    TestBed.inject(EuService).eu.set(usuario({ cliente_equipe: 'editar' }, 'ATENDIMENTO'));
    const { fixture, el } = await montar(EquipePage);
    await estabilizar(fixture, 2);
    const botao = el.querySelector('[data-abrir-convite]');
    expect(botao).not.toBeNull();
    expect(botao!.getAttribute('aria-controls')).toBeNull();
  });
});
