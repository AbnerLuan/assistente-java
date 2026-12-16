// Spec LD, LD4 (CALD.18): a tela "Leads do site". Lista com o WhatsApp formatado, filtros na URL, abrir conversa (link na hora, status em paralelo), mudar status com motivo, anotar, apagar com
// confirmação e "Cadastrar lead".
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { Confirmacao } from '../../shared/confirmacao';
import { LeadDoSite } from '../../core/api';
import { LeadsPage, filtroDaUrl, queryDoFiltro } from './leads.page';

let http: HttpTestingController;
let resposta = true;

const lead = (extra: Partial<LeadDoSite> = {}): LeadDoSite => ({
  id: 7, nome: 'Ana Souza', whatsapp: '5542900000001', nicho: 'estetica', volume: 'ate_20', pagina: '/estetica/', campanha: { fonte: 'meta' }, status: 'novo', motivo_perda: null,
  nota: 'Quer ver a agenda', envios: 1, politica_versao: '5', criado_em: new Date().toISOString(), atualizado_em: new Date().toISOString(), primeiro_contato_em: null,
  link_conversa: 'https://wa.me/5542999332773?text=Oi', ...extra,
});
const lista = (leads: LeadDoSite[], extra = {}) => ({ leads, total: leads.length, pagina: 1, por_pagina: 50, novos: leads.filter((l) => l.status === 'novo').length, ...extra });

function abrir(corpo: object | null = lista([lead()]), erro?: number) {
  TestBed.configureTestingModule({
    providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: Confirmacao, useValue: { perguntar: () => of(resposta) } }],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(LeadsPage);
  f.detectChanges();
  const r = http.expectOne((x) => x.url === '/api/equipe/leads');
  if (erro) r.flush({ detail: 'master' }, { status: erro, statusText: 'x' });
  else r.flush(corpo!);
  f.detectChanges();
  return { f, req: r.request };
}
const q = (f: { nativeElement: HTMLElement }, s: string) => f.nativeElement.querySelector<HTMLElement>(s)!;
const qa = (f: { nativeElement: HTMLElement }, s: string) => Array.from(f.nativeElement.querySelectorAll<HTMLElement>(s));

beforeEach(() => (resposta = true));
afterEach(() => http.verify());

describe('CALD.18: Leads do site', () => {
  it('abre com novos e em contato e mostra a linha com WhatsApp formatado, negócio, volume, status, origem e nota', () => {
    const { f, req } = abrir();
    expect(req.params.get('status')).toBe('novo,em_contato');
    expect(f.nativeElement.querySelectorAll('h1').length).toBe(1);
    expect(q(f, '[data-lead="7"] [data-whatsapp]').textContent).toBe('(42) 90000-0001');
    expect(q(f, '[data-lead="7"] [data-nome]').textContent).toContain('Ana Souza');
    expect(q(f, '[data-lead="7"] [data-nicho]').textContent).toBe('Estética');
    expect(q(f, '[data-lead="7"] [data-volume]').textContent).toBe('Até 20');
    expect(q(f, '[data-lead="7"] [data-status]').textContent).toBe('Novo');
    expect(q(f, '[data-lead="7"] [data-origem]').textContent).toBe('meta');
    expect(q(f, '[data-lead="7"] [data-nota]').textContent).toBe('Quer ver a agenda');
    expect(q(f, '[data-lead="7"] [data-quando]').textContent).toBe('agora');
  });

  it('sem leads: o estado vazio diz onde eles aparecem', () => {
    const { f } = abrir(lista([]));
    expect(q(f, '[data-vazio]').textContent).toContain('Nenhum lead ainda. Quem preencher o formulário do site aparece aqui.');
  });

  it('Abrir conversa: o link abre em nova aba (href do wa.me) e a chamada que muda o status sai em paralelo', () => {
    const { f } = abrir();
    const a = q(f, '[data-abrir-conversa]') as HTMLAnchorElement;
    expect(a.getAttribute('href')).toBe('https://wa.me/5542999332773?text=Oi');
    expect(a.getAttribute('target')).toBe('_blank');
    expect(a.getAttribute('rel')).toContain('noopener');
    a.addEventListener('click', (e) => e.preventDefault());
    a.click();
    const r = http.expectOne('/api/equipe/leads/7/abrir-conversa');
    expect(r.request.method).toBe('POST');
    r.flush({ link_conversa: 'x', status: 'em_contato' });
    http.expectOne((x) => x.url === '/api/equipe/leads').flush(lista([lead({ status: 'em_contato' })]));
    f.detectChanges();
    expect(q(f, '[data-status]').textContent).toBe('Em contato');
  });

  it('perdido pede o motivo antes de enviar; com o motivo manda status e motivo_perda', () => {
    const { f } = abrir();
    q(f, '[data-mudar-status]').click();
    f.detectChanges();
    const sel = q(f, '[data-editor-status]') as HTMLSelectElement;
    sel.value = 'perdido';
    sel.dispatchEvent(new Event('change'));
    f.detectChanges();
    q(f, '[data-salvar-editor]').click();
    f.detectChanges();
    expect(q(f, '[data-erro-editor]').textContent).toContain('motivo');
    http.expectNone('/api/equipe/leads/7');
    const m = q(f, '[data-editor-motivo]') as HTMLSelectElement;
    m.value = 'preco';
    m.dispatchEvent(new Event('change'));
    f.detectChanges();
    q(f, '[data-salvar-editor]').click();
    const r = http.expectOne('/api/equipe/leads/7');
    expect(r.request.method).toBe('PATCH');
    expect(r.request.body).toEqual({ status: 'perdido', motivo_perda: 'preco' });
    r.flush(lead({ status: 'perdido', motivo_perda: 'preco' }));
    http.expectOne((x) => x.url === '/api/equipe/leads').flush(lista([]));
  });

  it('Anotar manda a nota aparada; nota vazia vira null', () => {
    const { f } = abrir();
    q(f, '[data-anotar]').click();
    f.detectChanges();
    const t = q(f, '[data-editor-nota]') as HTMLTextAreaElement;
    t.value = '   ';
    t.dispatchEvent(new Event('input'));
    q(f, '[data-salvar-editor]').click();
    const r = http.expectOne('/api/equipe/leads/7');
    expect(r.request.body).toEqual({ nota: null });
    r.flush(lead({ nota: null }));
    http.expectOne((x) => x.url === '/api/equipe/leads').flush(lista([lead({ nota: null })]));
  });

  it('Apagar pede confirmação ("não tem volta"); sim apaga, não não chama a API; 403 vira frase', () => {
    const { f } = abrir();
    resposta = false;
    q(f, '[data-apagar]').click();
    http.expectNone('/api/equipe/leads/7');
    resposta = true;
    q(f, '[data-apagar]').click();
    const r = http.expectOne('/api/equipe/leads/7');
    expect(r.request.method).toBe('DELETE');
    r.flush({ detail: 'administrador' }, { status: 403, statusText: 'Forbidden' });
    f.detectChanges();
    expect(q(f, '[data-erro]').textContent).toContain('Só o dono');
  });

  it('Cadastrar lead: valida o WhatsApp na tela e envia o formulário ao servidor', () => {
    const { f } = abrir();
    q(f, '[data-cadastrar-lead]').click();
    f.detectChanges();
    const nome = q(f, '#lead-nome') as HTMLInputElement;
    nome.value = 'Bia';
    nome.dispatchEvent(new Event('input'));
    const zap = q(f, '#lead-whatsapp') as HTMLInputElement;
    zap.value = '123';
    zap.dispatchEvent(new Event('input'));
    q(f, '[data-salvar-lead]').click();
    f.detectChanges();
    expect(q(f, '[data-erro-whatsapp]')).not.toBeNull();
    http.expectNone((x) => x.method === 'POST');
    zap.value = '(42) 90000-0002';
    zap.dispatchEvent(new Event('input'));
    q(f, '[data-salvar-lead]').click();
    const r = http.expectOne((x) => x.method === 'POST' && x.url === '/api/equipe/leads');
    expect(r.request.body).toEqual({ nome: 'Bia', whatsapp: '(42) 90000-0002', nicho: 'estetica', volume: null });
    r.flush(lead({ id: 9 }));
    http.expectOne((x) => x.url === '/api/equipe/leads' && x.method === 'GET').flush(lista([lead({ id: 9 })]));
  });

  it('o filtro vai para a URL (só o que foge do padrão) e volta dela', () => {
    expect(queryDoFiltro({ status: ['novo', 'em_contato'], nicho: '', dias: 0, busca: '', pagina: 1 })).toEqual({ status: null, nicho: null, dias: null, busca: null, pagina: null });
    expect(queryDoFiltro({ status: [], nicho: 'outro', dias: 30, busca: ' ana ', pagina: 2 })).toEqual({ status: 'todos', nicho: 'outro', dias: '30', busca: 'ana', pagina: '2' });
    const url = new URLSearchParams('status=perdido&nicho=estetica&dias=7&busca=ana&pagina=3');
    expect(filtroDaUrl(url)).toEqual({ status: ['perdido'], nicho: 'estetica', dias: 7, busca: 'ana', pagina: 3 });
    expect(filtroDaUrl(new URLSearchParams('status=xx&dias=5&nicho=zz'))).toEqual({ status: ['novo', 'em_contato'], nicho: '', dias: 0, busca: '', pagina: 1 });
  });

  it('mudar o filtro navega com a query e a lista recarrega pela URL', () => {
    const { f } = abrir();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const s = q(f, '[data-filtro-nicho]') as HTMLSelectElement;
    s.value = 'outro';
    s.dispatchEvent(new Event('change'));
    expect(navegar).toHaveBeenCalledWith([], expect.objectContaining({ queryParams: expect.objectContaining({ nicho: 'outro', pagina: null }) }));
  });

  it('sem permissão (403) mostra a frase em vez da lista', () => {
    const { f } = abrir(null, 403);
    expect(q(f, '[data-erro]').textContent).toContain('Só a equipe');
    expect(qa(f, '[data-lead]').length).toBe(0);
  });
});
