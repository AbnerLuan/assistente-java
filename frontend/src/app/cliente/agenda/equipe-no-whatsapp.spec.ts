// Spec AG7 (DG7.8 a DG7.11) no front: grupo da equipe, avisos, hora do resumo e telefones do dono. Componente real, API simulada, dados sintéticos, sem WhatsApp.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { NumerosService } from '../../numeros/numeros.service';
import { EquipeNoWhatsapp, GRUPO_FORA_DA_LISTA, GRUPOS_INDISPONIVEIS, HORA_VALIDA } from './equipe-no-whatsapp';

const AVISOS = { avisos: { resumo: true, marcado_ia: false }, resumo_hora: '07:30', grupo_sem_prefixo: false, telefones: [{ id: 5, telefone: '5500000000001', opera: false }] };

async function montar(grupo: string | null) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const numeros = TestBed.inject(NumerosService);
  numeros.lista.set([{ id: 7, apelido: 'Recepção', telefone: '5500000000007', status: 'conectado' } as never]);
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(EquipeNoWhatsapp);
  fixture.detectChanges();
  http.expectOne('/api/cliente/agenda/avisos').flush(AVISOS);
  http.expectOne('/api/cliente/agenda/numeros/7/grupos').flush([{ jid: '1203@g.us', nome: 'Equipe' }]);
  await fixture.whenStable();
  http.expectOne('/api/cliente/agenda/numeros/7/grupo').flush({ numero_id: 7, grupo_jid: grupo });
  await fixture.whenStable();
  fixture.detectChanges();
  return { fixture, http };
}

async function assentar(fixture: { whenStable(): Promise<unknown>; detectChanges(): void }) {
  await fixture.whenStable();
  fixture.detectChanges();
}

describe('Equipe pelo WhatsApp (AG7)', () => {
  it('mostra os avisos gravados, o telefone do dono e o aviso de que a IA não responde a eles', async () => {
    const { fixture, http } = await montar('1203@g.us');
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector<HTMLInputElement>('[data-aviso="marcado_ia"]')!.checked).toBe(false);
    expect(el.querySelector<HTMLInputElement>('[data-aviso="resumo"]')!.checked).toBe(true);
    expect(el.querySelector('[data-telefones]')!.textContent).toContain('(00) 00000-0001');
    expect(el.textContent).toContain('Estes números não recebem respostas da IA.');
    expect(el.textContent).toContain('avisos de transferência também vão para esse grupo');
    expect(el.textContent).toContain('As mudanças desta seção são salvas na hora.');
    expect(el.textContent).toContain('Crie um grupo com o número do negócio e quem cuida da agenda, depois escolha aqui.');
    expect(el.querySelector('h2')).toBeNull();
    expect(el.querySelector<HTMLSelectElement>('[data-grupo]')!.value).toBe('1203@g.us');
    http.verify();
  });

  it('grava os avisos e a hora do resumo, e recusa hora inválida sem chamar o servidor', async () => {
    const { fixture, http } = await montar(null);
    const el: HTMLElement = fixture.nativeElement;
    const hora = el.querySelector<HTMLInputElement>('[data-resumo-hora]')!;
    hora.value = '25:99';
    hora.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-salvar-avisos]')!.click();
    await assentar(fixture);
    http.expectNone('/api/cliente/agenda/avisos');
    expect(el.querySelector('[data-erro="avisos"]')!.textContent).toContain('07:30');
    hora.value = '08:15';
    hora.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-salvar-avisos]')!.click();
    const req = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/cliente/agenda/avisos');
    expect(req.request.body).toEqual({ avisos: { resumo: true, marcado_ia: false }, resumo_hora: '08:15' });
    req.flush({ ...AVISOS, resumo_hora: '08:15' });
    await assentar(fixture);
    expect(el.querySelector('[data-salvo="avisos"]')).not.toBeNull();
    http.verify();
  });

  it('adiciona e remove telefone do dono pelas rotas', async () => {
    const { fixture, http } = await montar(null);
    const el: HTMLElement = fixture.nativeElement;
    const campo = el.querySelector<HTMLInputElement>('[data-telefone]')!;
    campo.value = '5500000000002';
    campo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-adicionar]')!.click();
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/cliente/agenda/avisos/telefones');
    expect(post.request.body).toEqual({ telefone: '5500000000002' });
    post.flush({ id: 6, telefone: '5500000000002' });
    await assentar(fixture);
    http.expectOne('/api/cliente/agenda/avisos').flush({ ...AVISOS, telefones: [...AVISOS.telefones, { id: 6, telefone: '5500000000002' }] });
    await assentar(fixture);
    el.querySelector<HTMLButtonElement>('[data-remover="5"]')!.click();
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/cliente/agenda/avisos/telefones/5').flush({ ok: true });
    await assentar(fixture);
    http.expectOne('/api/cliente/agenda/avisos').flush({ ...AVISOS, telefones: [{ id: 6, telefone: '5500000000002' }] });
    await assentar(fixture);
    expect(el.querySelector('[data-telefones]')!.textContent).not.toContain('5500000000001');
    http.verify();
  });

  it('escolhe e desliga o grupo da equipe (null)', async () => {
    const { fixture, http } = await montar('1203@g.us');
    const sel = (fixture.nativeElement as HTMLElement).querySelector<HTMLSelectElement>('[data-grupo]')!;
    sel.value = '';
    sel.dispatchEvent(new Event('change'));
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/cliente/agenda/numeros/7/grupo');
    expect(put.request.body).toEqual({ grupo_jid: null });
    put.flush({ numero_id: 7, grupo_jid: null });
    http.verify();
  });

  it('o grupo sem nome aparece como "Grupo sem nome" e o jid nunca aparece na tela', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    TestBed.inject(NumerosService).lista.set([{ id: 7, apelido: 'Recepção', telefone: '5500000000007', status: 'conectado' } as never]);
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(EquipeNoWhatsapp);
    fixture.detectChanges();
    http.expectOne('/api/cliente/agenda/avisos').flush(AVISOS);
    http.expectOne('/api/cliente/agenda/numeros/7/grupos').flush([{ jid: '1203@g.us', nome: '' }]);
    await fixture.whenStable();
    http.expectOne('/api/cliente/agenda/numeros/7/grupo').flush({ numero_id: 7, grupo_jid: '1203@g.us' });
    await assentar(fixture);
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector<HTMLSelectElement>('[data-grupo]')!.selectedOptions[0].textContent).toContain('Grupo sem nome');
    expect(el.textContent).not.toContain('@g.us');
  });

  it('sem grupos, mostra o passo a passo em destaque', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    TestBed.inject(NumerosService).lista.set([{ id: 7, apelido: 'Recepção', telefone: '5500000000007', status: 'conectado' } as never]);
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(EquipeNoWhatsapp);
    fixture.detectChanges();
    http.expectOne('/api/cliente/agenda/avisos').flush(AVISOS);
    http.expectOne('/api/cliente/agenda/numeros/7/grupos').flush([]);
    await fixture.whenStable();
    http.expectOne('/api/cliente/agenda/numeros/7/grupo').flush({ numero_id: 7, grupo_jid: null });
    await assentar(fixture);
    const texto = (fixture.nativeElement as HTMLElement).querySelector('[data-passo-a-passo]')!.textContent!;
    expect(texto).toContain('Este número ainda não participa de nenhum grupo.');
    expect(texto).toContain('Crie um grupo com o número do negócio');
  });

  it('número desconectado (502) mostra a mensagem clara, nunca HTTP 502', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    TestBed.inject(NumerosService).lista.set([{ id: 7, apelido: 'Recepção', telefone: '5500000000007', status: 'conectado' } as never]);
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(EquipeNoWhatsapp);
    fixture.detectChanges();
    http.expectOne('/api/cliente/agenda/avisos').flush(AVISOS);
    http.expectOne('/api/cliente/agenda/numeros/7/grupos').flush({ detail: 'evolution_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    await assentar(fixture);
    const erro = (fixture.nativeElement as HTMLElement).querySelector('[data-erro="grupo"]')!.textContent!;
    expect(erro).toContain(GRUPOS_INDISPONIVEIS);
    expect(erro).not.toContain('HTTP');
    http.verify();
  });

  it('trocar de número limpa grupos, grupo e erro antes da nova carga', async () => {
    const { fixture, http } = await montar('1203@g.us');
    const numeros = TestBed.inject(NumerosService);
    numeros.lista.set([
      { id: 7, apelido: 'Recepção', telefone: '5500000000007', status: 'conectado' } as never,
      { id: 8, apelido: 'Vendas', telefone: '5500000000008', status: 'conectado' } as never,
    ]);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const seletor = el.querySelector<HTMLSelectElement>('#ag-equipe-numero');
    seletor!.value = '8';
    seletor!.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.querySelector<HTMLSelectElement>('[data-grupo]')!.options.length).toBe(1);
    http.expectOne('/api/cliente/agenda/numeros/8/grupos').flush({ detail: 'x' }, { status: 502, statusText: 'Bad Gateway' });
    await assentar(fixture);
    expect(el.querySelector('[data-erro="grupo"]')).not.toBeNull();
    seletor!.value = '7';
    seletor!.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.querySelector('[data-erro="grupo"]')).toBeNull();
    http.expectOne('/api/cliente/agenda/numeros/7/grupos').flush([{ jid: '1203@g.us', nome: 'Equipe' }]);
    await fixture.whenStable();
    http.expectOne('/api/cliente/agenda/numeros/7/grupo').flush({ numero_id: 7, grupo_jid: null });
  });

  it('o 422 do grupo aparece junto ao select, com texto claro, e o select volta ao valor salvo', async () => {
    const { fixture, http } = await montar('1203@g.us');
    const el: HTMLElement = fixture.nativeElement;
    const sel = el.querySelector<HTMLSelectElement>('[data-grupo]')!;
    sel.value = '';
    sel.dispatchEvent(new Event('change'));
    http.expectOne((r) => r.method === 'PUT').flush({ detail: 'grupo interno não está entre os grupos do WhatsApp deste número' }, { status: 422, statusText: 'Unprocessable' });
    await assentar(fixture);
    const erro = el.querySelector('[data-erro="grupo"]')!;
    expect(erro.textContent).toContain(GRUPO_FORA_DA_LISTA);
    expect(sel.getAttribute('aria-describedby')).toBe(erro.id);
    expect(sel.value).toBe('1203@g.us');
  });

  it('o 422 da hora sai só com a mensagem, sem o nome interno do campo', async () => {
    const { fixture, http } = await montar(null);
    const el: HTMLElement = fixture.nativeElement;
    el.querySelector<HTMLButtonElement>('[data-salvar-avisos]')!.click();
    http.expectOne((r) => r.method === 'PUT' && r.url === '/api/cliente/agenda/avisos').flush(
      { detail: [{ loc: ['body', 'resumo_hora'], msg: 'escolha uma hora entre 06:00 e 19:59' }] },
      { status: 422, statusText: 'Unprocessable' },
    );
    await assentar(fixture);
    const erro = el.querySelector('[data-erro="avisos"]')!;
    expect(erro.textContent).toContain('Escolha uma hora entre 06:00 e 19:59');
    expect(erro.textContent).not.toContain('resumo_hora');
    expect(el.querySelector('[data-resumo-hora]')!.getAttribute('aria-describedby')).toBe(erro.id);
  });

  it('CAGD.14 mostra e salva quem comanda a agenda e o grupo sem prefixo', async () => {
    const { fixture, http } = await montar('1203@g.us');
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-aviso-do-grupo]')!.textContent).toContain('Todas as pessoas do grupo comandam a agenda');
    expect(el.querySelector('[data-exemplos]')!.textContent).toContain('como está quinta?');
    const opera = el.querySelector<HTMLInputElement>('[data-opera="5"]')!;
    expect(opera.checked).toBe(false);
    opera.click();
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/cliente/agenda/avisos/telefones/5');
    expect(put.request.body).toEqual({ opera: true });
    put.flush({ id: 5, telefone: '5500000000001', opera: true });
    await assentar(fixture);
    expect(opera.checked).toBe(true);
    const grupo = el.querySelector<HTMLInputElement>('[data-sem-prefixo]')!;
    grupo.click();
    const doGrupo = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/cliente/agenda/avisos');
    expect(doGrupo.request.body).toEqual({ grupo_sem_prefixo: true });
    doGrupo.flush({ ...AVISOS, grupo_sem_prefixo: true });
    await assentar(fixture);
    expect(grupo.checked).toBe(true);
    expect(el.textContent).toContain('é só escrever ou mandar um áudio');
    http.verify();
  });

  it('CAGD.14 a recusa do servidor devolve a caixa ao que está salvo', async () => {
    const { fixture, http } = await montar(null);
    const el: HTMLElement = fixture.nativeElement;
    const grupo = el.querySelector<HTMLInputElement>('[data-sem-prefixo]')!;
    grupo.click();
    http.expectOne((r) => r.method === 'PUT').flush({ detail: 'x' }, { status: 403, statusText: 'Forbidden' });
    await assentar(fixture);
    expect(grupo.checked).toBe(false);
    const opera = el.querySelector<HTMLInputElement>('[data-opera="5"]')!;
    opera.click();
    http.expectOne((r) => r.method === 'PUT').flush({ detail: 'x' }, { status: 403, statusText: 'Forbidden' });
    await assentar(fixture);
    expect(opera.checked).toBe(false);
    http.verify();
  });

  it('CAGD.14 quem só vê não muda as caixas', async () => {
    const { fixture } = await montar(null);
    fixture.componentRef.setInput('editavel', false);
    await assentar(fixture);
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector<HTMLInputElement>('[data-opera="5"]')!.disabled).toBe(true);
    expect(el.querySelector<HTMLInputElement>('[data-sem-prefixo]')!.closest('fieldset')!.disabled).toBe(true);
  });

  it('a hora do resumo segue HH:MM', () => {
    expect(HORA_VALIDA.test('07:30')).toBe(true);
    expect(HORA_VALIDA.test('24:00')).toBe(false);
  });
});
