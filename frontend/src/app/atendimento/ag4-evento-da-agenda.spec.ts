// AG4, item 9: o evento "agenda" aparece na linha do tempo da conversa (aba Eventos do painel da equipe) e na do cliente, sem dado do contato.
import { ComponentFixture } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { EventoAtendimento } from '../core/api';
import { eventoDoCliente } from '../cliente/rotulos-do-cliente';
import { descricaoDoEventoDaAgenda } from '../shared/evento-da-agenda';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { BASE, bombear, detalheConversa, el, limparBed, prepararBed, texto } from '../test/spec39';

const ROTAS: Routes = [{ path: 'atendimento/:id', component: AtendimentoConversaPage }];
let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({ rotas: ROTAS });
});
afterEach(() => limparBed());

function evento(id: number, acao: string, origem: string): EventoAtendimento {
  return {
    id,
    tipo: 'agenda',
    de: null,
    para: null,
    origem,
    dados: { acao, compromisso_id: 7, evento_id: id, inicio: '2026-10-19T18:00:00Z' },
    criado_em: '2026-10-16T14:30:00',
  };
}

describe('AG4 evento da agenda na linha do tempo', () => {
  it('descreve cada ação com quem fez e o horário, e ignora o que não é da agenda', () => {
    expect(descricaoDoEventoDaAgenda(evento(1, 'criado', 'ia'))).toMatch(/^📅 Marcado pela IA · 19\/10 às \d\d:\d\d$/);
    expect(descricaoDoEventoDaAgenda(evento(2, 'aprovado', 'painel'))).toContain('Aprovado pela equipe');
    expect(descricaoDoEventoDaAgenda(evento(3, 'remarcado', 'ia'))).toContain('Remarcado pela IA');
    expect(descricaoDoEventoDaAgenda(evento(4, 'cancelado', 'ia'))).toContain('Cancelado pela IA');
    expect(descricaoDoEventoDaAgenda(evento(5, 'expirado', 'sistema'))).toContain('Venceu sem aprovação');
    expect(descricaoDoEventoDaAgenda({ tipo: 'estado_alterado', origem: 'ia' })).toBeNull();
  });

  it('a aba Eventos do detalhe mostra o evento da agenda', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento/10');
    http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/conversas/10`).flush(detalheConversa({ eventos: [evento(1, 'criado', 'ia')] }));
    await bombear(h.fixture as ComponentFixture<unknown>);
    const tabela = el(h.fixture as ComponentFixture<unknown>).querySelector('table[aria-label="Eventos"]');
    expect(texto(tabela)).toContain('📅 Marcado pela IA');
    expect(texto(tabela)).not.toContain('agenda ·');
  });

  it('a linha do tempo do cliente também mostra', () => {
    expect(eventoDoCliente(evento(1, 'cancelado', 'ia'))).toContain('📅 Cancelado pela IA');
  });
});
