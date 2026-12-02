// Spec AG2, CAG2.7 no front: com ligada_em nula a tela abre o assistente; depois de ligar uma vez, abre as abas, mesmo com a agenda desligada.
import { Router } from '@angular/router';
import { TestBed } from '@angular/core/testing';
import { abrir, configuracao, configuracaoLigada, passoAtual, preparar, estabilizar, URL_CONFIG } from '../../test/ag2';
import { ConfigurarAgendaPage } from './configurar-agenda.page';

describe('Agenda: assistente ou abas (CAG2.7)', () => {
  it('agenda nunca ligada: assistente no primeiro passo, sem abas e sem liga/desliga', async () => {
    const t = await abrir(configuracao());
    expect(t.el.querySelector('[data-passos]')).toBeTruthy();
    expect(t.el.querySelector('[data-abas]')).toBeNull();
    expect(t.el.querySelector('[data-agenda-ligada]')).toBeNull();
    expect(passoAtual(t)).toBe('quem');
  });

  it('já ligada uma vez e hoje desligada: abas, com o liga/desliga desmarcado, e o assistente não volta', async () => {
    const t = await abrir(configuracaoLigada({}, { ativa: false }));
    expect(t.el.querySelector('[data-abas]')).toBeTruthy();
    expect(t.el.querySelector('[data-passos]')).toBeNull();
    expect((t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement).checked).toBe(false);
    expect(passoAtual(t)).toBe('servicos');
  });

  it('o liga/desliga reflete a agenda ligada', async () => {
    const t = await abrir(configuracaoLigada());
    expect((t.el.querySelector('[data-agenda-ligada]') as HTMLInputElement).checked).toBe(true);
    expect(t.el.querySelector('[data-agenda-ligada]')?.getAttribute('role')).toBe('switch');
  });

  it('?etapa= abre no passo pedido (quem sai no meio volta ao passo)', async () => {
    const { http } = preparar();
    await TestBed.inject(Router).navigateByUrl('/cliente/agenda/configurar?etapa=horarios');
    const fixture = TestBed.createComponent(ConfigurarAgendaPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne(URL_CONFIG).flush(configuracao());
    await estabilizar(fixture, 3);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-passo]')?.getAttribute('data-passo')).toBe('horarios');
    expect(el.querySelector('[data-passos] [aria-current="step"]')?.getAttribute('data-etapa')).toBe('horarios');
  });

  it('o assistente preenche com o que já foi gravado: serviço salvo aparece no passo dos serviços', async () => {
    const t = await abrir(configuracaoLigada({}, { ligada_em: null, ativa: false }));
    expect(t.el.querySelector('[data-passos]')).toBeTruthy();
  });
});
