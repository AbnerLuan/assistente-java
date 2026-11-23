// QA da spec 33 (painel), CA33.5: avisos no design system (sem Tailwind, spartan nem @ng-icons), sucesso
// some em 3 s, erro fica até "Fechar aviso", limite de 3 na tela, regiões separadas. Relógio falso.
import { HttpErrorResponse } from '@angular/common/http';
import { TestBed, ComponentFixture } from '@angular/core/testing';
import { Avisos, AvisosComponent } from './avisos';

let avisos: Avisos;
let f: ComponentFixture<AvisosComponent>;

const raiz = () => f.nativeElement as HTMLElement;
const txt = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const status = () => raiz().querySelector('[role="status"]')!;
const alerta = () => raiz().querySelector('[role="alert"]')!;

async function atualizar(): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

beforeEach(async () => {
  vi.useFakeTimers();
  TestBed.configureTestingModule({});
  avisos = TestBed.inject(Avisos);
  f = TestBed.createComponent(AvisosComponent);
  await atualizar();
});

afterEach(() => {
  f.destroy();
  vi.useRealTimers();
});

describe('CA33.5 avisos', () => {
  it('CA33_5_sucesso_usa_otz_mensagem_sucesso_pi_check_circle_e_botao_fechar_do_design_system', async () => {
    avisos.sucesso('Salvo.');
    await atualizar();
    const item = status().querySelector<HTMLElement>('[data-tipo="sucesso"]')!;
    expect(item.classList.contains('otz-mensagem')).toBe(true);
    expect(item.classList.contains('otz-mensagem--sucesso')).toBe(true);
    expect(item.classList.contains('otz-mensagem--erro')).toBe(false);
    expect(item.querySelector('i.pi.pi-check-circle')!.getAttribute('aria-hidden')).toBe('true');
    expect(txt(item)).toBe('Salvo.');
    const fechar = item.querySelector<HTMLButtonElement>('button')!;
    expect(fechar.getAttribute('aria-label')).toBe('Fechar aviso');
    expect(fechar.type).toBe('button');
    expect(fechar.classList.contains('otz-botao')).toBe(true);
    expect(fechar.classList.contains('otz-botao--icone')).toBe(true);
    expect(fechar.querySelector('i.pi.pi-times')).not.toBeNull();
  });

  it('CA33_5_erro_usa_otz_mensagem_erro_pi_times_circle_e_fica_na_regiao_alert', async () => {
    avisos.erro(null, 'Falhou.');
    await atualizar();
    const item = alerta().querySelector<HTMLElement>('[data-tipo="erro"]')!;
    expect(item.classList.contains('otz-mensagem--erro')).toBe(true);
    expect(item.classList.contains('otz-mensagem--sucesso')).toBe(false);
    expect(item.querySelector('i.pi.pi-times-circle')).not.toBeNull();
    expect(txt(item)).toContain('Falhou.');
    // regiões separadas: nada de erro em status, nada de sucesso em alert
    expect(status().querySelector('[data-tipo="erro"]')).toBeNull();
    avisos.sucesso('Ok.');
    await atualizar();
    expect(alerta().querySelector('[data-tipo="sucesso"]')).toBeNull();
    expect(status().getAttribute('aria-live')).toBe('polite');
  });

  it('CA33_5_nenhuma_classe_de_tailwind_spartan_ou_ng_icons', async () => {
    avisos.sucesso('A');
    avisos.erro(new Error('x'), 'B');
    await atualizar();
    const host = raiz();
    const permitida = (c: string) => /^(otz-|pi$|pi-|avisos|ng-|_ng)/.test(c);
    const todas = [host, ...Array.from(host.querySelectorAll('*'))].flatMap((e) => Array.from(e.classList));
    expect(todas.length).toBeGreaterThan(0);
    const fora = todas.filter((c) => !permitida(c) || /^ng-(icon|star)/.test(c));
    expect(fora).toEqual([]);
    expect(host.querySelector('ng-icon, [hlmBtn], [class*="hlm"], [class*="spartan"]')).toBeNull();
    expect(host.querySelector('svg')).toBeNull();
    // utilitários típicos do Tailwind
    const html = host.innerHTML;
    for (const t of ['flex ', 'fixed', 'bottom-4', 'right-4', 'w-[360px]', 'rounded-md', 'text-sm', 'bg-surface']) {
      expect(html, t).not.toContain(`class="${t}`);
    }
    for (const c of todas) expect(c).not.toMatch(/^(flex|fixed|rounded|text-|bg-|px-|py-|gap-|size-|shadow-)/);
  });

  it('CA33_5_o_componente_nao_e_mais_ligado_ao_tailwind_nem_a_pilha_tem_largura_fixa_de_360px', async () => {
    avisos.sucesso('A');
    await atualizar();
    const host = raiz();
    expect(host.classList.contains('avisos')).toBe(true);
    expect(host.className).not.toMatch(/w-\[360px\]/);
    // estilos do componente aplicados: o CSS é do componente, com min() e sem 360px fixo
    const css = Array.from(document.querySelectorAll('style'))
      .map((s) => s.textContent ?? '')
      .filter((t) => t.includes('avisos__'))
      .join('\n');
    if (css) {
      expect(css).toContain('min(22.5rem');
      expect(css).not.toMatch(/width:\s*360px/);
      expect(css).toContain('--otz-shadow-overlay');
      expect(css).not.toMatch(/#[0-9a-fA-F]{3,6}\b/); // só tokens
    }
  });

  it('CA33_5_sucesso_some_em_3_s_e_nao_antes', async () => {
    avisos.sucesso('Salvo.');
    await atualizar();
    await vi.advanceTimersByTimeAsync(2999);
    expect(avisos.lista().length).toBe(1);
    await vi.advanceTimersByTimeAsync(1);
    await atualizar();
    expect(avisos.lista().length).toBe(0);
    expect(status().querySelector('[data-tipo]')).toBeNull();
  });

  it('CA33_5_erro_continua_na_tela_depois_de_8_s_e_de_um_minuto', async () => {
    avisos.erro(new Error('x'), 'Falhou.');
    await atualizar();
    await vi.advanceTimersByTimeAsync(8000);
    await atualizar();
    expect(alerta().querySelector('[data-tipo="erro"]')).not.toBeNull();
    await vi.advanceTimersByTimeAsync(60_000);
    await atualizar();
    expect(avisos.lista().length).toBe(1);
  });

  it('CA33_5_erro_some_ao_clicar_em_fechar_aviso_e_so_ele', async () => {
    avisos.erro(null, 'Erro 1.');
    avisos.erro(null, 'Erro 2.');
    await atualizar();
    alerta().querySelectorAll<HTMLButtonElement>('button[aria-label="Fechar aviso"]')[0].click();
    await atualizar();
    const restantes = Array.from(alerta().querySelectorAll('[data-tipo="erro"]')).map((e) => txt(e));
    expect(restantes.length).toBe(1);
    expect(restantes[0]).toContain('Erro 2.');
  });

  it('CA33_5_fechar_sucesso_antes_dos_3_s_e_o_timer_depois_nao_quebra_nem_fecha_outro', async () => {
    avisos.sucesso('A');
    await atualizar();
    status().querySelector<HTMLButtonElement>('button')!.click();
    avisos.erro(new Error('x'), 'E.');
    await atualizar();
    await vi.advanceTimersByTimeAsync(3500);
    await atualizar();
    expect(avisos.lista().map((a) => a.tipo)).toEqual(['erro']);
  });

  it('CA33_5_o_quarto_aviso_tira_o_mais_antigo', async () => {
    avisos.erro(null, 'E1');
    avisos.erro(null, 'E2');
    avisos.erro(null, 'E3');
    avisos.erro(null, 'E4');
    await atualizar();
    expect(avisos.lista().map((a) => a.mensagem)).toEqual(['E2', 'E3', 'E4']);
    expect(alerta().querySelectorAll('[data-tipo="erro"]').length).toBe(3);
  });

  it('CA33_5_limite_de_3_conta_sucesso_e_erro_juntos', async () => {
    avisos.erro(null, 'E1');
    avisos.sucesso('S1');
    avisos.sucesso('S2');
    avisos.sucesso('S3');
    await atualizar();
    expect(avisos.lista().map((a) => a.mensagem)).toEqual(['S1', 'S2', 'S3']);
  });

  it('CA33_5_erro_empurrado_por_excesso_nao_deixa_timer_que_feche_o_novo', async () => {
    // ids nunca se repetem: o timer de um sucesso expulso não fecha outro aviso
    avisos.sucesso('S1');
    avisos.erro(null, 'E1');
    avisos.erro(null, 'E2');
    avisos.erro(null, 'E3'); // expulsa S1
    await vi.advanceTimersByTimeAsync(3000);
    expect(avisos.lista().map((a) => a.mensagem)).toEqual(['E1', 'E2', 'E3']);
  });

  it('CA33_5_mensagem_longa_e_html_viram_texto_e_quebram_linha', async () => {
    const longa = 'x'.repeat(2000);
    avisos.erro(null, `<img src=x onerror=alert(1)>${longa}`);
    await atualizar();
    const item = alerta().querySelector('[data-tipo="erro"]')!;
    expect(item.querySelector('img')).toBeNull();
    expect(txt(item)).toContain('<img src=x onerror=alert(1)>');
    expect(item.querySelector('p')).not.toBeNull();
  });

  it('CA33_5_erro_com_detail_da_api_usa_o_detail_e_unicode_passa', async () => {
    avisos.erro(new HttpErrorResponse({ error: { detail: 'Número inválido: 日本語 ✓' }, status: 422 }), 'Padrão.');
    await atualizar();
    expect(txt(alerta().querySelector('[data-tipo="erro"]'))).toContain('Número inválido: 日本語 ✓');
  });

  it('CA33_5_fechar_id_inexistente_e_idempotente', () => {
    avisos.sucesso('A');
    avisos.fechar(9999);
    avisos.fechar(9999);
    expect(avisos.lista().length).toBe(1);
  });

  it('CA33_5_aviso_com_prefixo_de_conversa', async () => {
    avisos.erro(new Error('x'), 'Falhou.', 'Ana');
    expect(avisos.lista()[0].mensagem.startsWith('Ana: ')).toBe(true);
  });
});
