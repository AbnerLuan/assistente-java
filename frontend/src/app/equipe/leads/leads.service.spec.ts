// Spec LD, LD4 (CALD.18): as funções puras da tela de leads e o contador do menu.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LeadDoSite } from '../../core/api';
import { INTERVALO_LEADS_NOVOS_MS, LeadsNovosService, normalizarWhatsapp, notaCortada, origemDoLead, quandoRelativo, whatsappFormatado } from './leads.service';

const lead = (extra: Partial<LeadDoSite> = {}): LeadDoSite => ({
  id: 1, nome: 'Ana', whatsapp: '5542900000001', nicho: 'estetica', volume: null, pagina: '/estetica/', campanha: {}, status: 'novo', motivo_perda: null, nota: null,
  envios: 1, politica_versao: '5', criado_em: '2026-12-16T12:00:00Z', atualizado_em: '2026-12-16T12:00:00Z', primeiro_contato_em: null, link_conversa: 'https://wa.me/x', ...extra,
});

describe('CALD.18: formatos da tela de leads', () => {
  it('formata o WhatsApp com e sem o nono dígito e deixa o resto como veio', () => {
    expect(whatsappFormatado('5542999999999')).toBe('(42) 99999-9999');
    expect(whatsappFormatado('554299999999')).toBe('(42) 9999-9999');
    expect(whatsappFormatado('abc')).toBe('abc');
  });

  it('normaliza como o servidor: com ou sem 55, DDD brasileiro, vazio quando não vale', () => {
    expect(normalizarWhatsapp('(42) 99999-9999')).toBe('5542999999999');
    expect(normalizarWhatsapp('+55 42 99999-9999')).toBe('5542999999999');
    expect(normalizarWhatsapp('(10) 99999-9999')).toBe('');
    expect(normalizarWhatsapp('999')).toBe('');
    expect(normalizarWhatsapp('+1 415 555 2671')).toBe('');
    expect(normalizarWhatsapp('(42) 89999-9999')).toBe('');
    expect(normalizarWhatsapp('(42) 9333-4444')).toBe('');
    expect(normalizarWhatsapp('(42) 3333-4444')).toBe('554233334444');
  });

  it('diz o tempo em palavras', () => {
    const agora = new Date('2026-12-16T15:00:00Z');
    expect(quandoRelativo('2026-12-16T14:59:30Z', agora)).toBe('agora');
    expect(quandoRelativo('2026-12-16T14:55:00Z', agora)).toBe('há 5 min');
    expect(quandoRelativo('2026-12-16T12:00:00Z', agora)).toBe('há 3 h');
    expect(quandoRelativo('2026-12-15T12:00:00Z', agora)).toBe('ontem');
    expect(quandoRelativo('2026-12-12T12:00:00Z', agora)).toBe('há 4 dias');
    expect(quandoRelativo('2026-12-16T16:00:00Z', agora)).toBe('agora');
  });

  it('origem: manual, fonte, campanha ou a página; nota cortada com reticências', () => {
    expect(origemDoLead(lead({ pagina: 'manual' }))).toBe('manual');
    expect(origemDoLead(lead({ campanha: { fonte: 'meta', utm_campaign: 'x' } }))).toBe('meta');
    expect(origemDoLead(lead({ campanha: { utm_campaign: 'verao' } }))).toBe('verao');
    expect(origemDoLead(lead())).toBe('/estetica/');
    expect(notaCortada(null)).toBe('');
    expect(notaCortada('a'.repeat(100), 10)).toBe(`${'a'.repeat(10)}…`);
  });
});

describe('CALD.18: contador de leads novos do menu', () => {
  it('consulta os novos, mostra o total e para ao desativar', () => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const servico = TestBed.inject(LeadsNovosService);
    servico.acompanhar(true);
    vi.advanceTimersByTime(0);
    http.expectOne((r) => r.url === '/api/equipe/leads' && r.params.get('status') === 'novo').flush({ leads: [], total: 3, pagina: 1, por_pagina: 50, novos: 3 });
    expect(servico.total()).toBe(3);
    expect(servico.temNovos()).toBe(true);
    vi.advanceTimersByTime(INTERVALO_LEADS_NOVOS_MS);
    http.expectOne((r) => r.url === '/api/equipe/leads').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    expect(servico.total()).toBeNull();
    servico.acompanhar(false);
    http.verify();
    vi.useRealTimers();
  });
});
