// Spec AG5 (DG5.11) na aba "IA e avisos": os textos editáveis com a prévia, a hora do aviso à equipe, o erro do servidor no campo e o corpo só com o que mudou.
import { diaDeAmanha } from './modelo-de-texto';
import { abrir, configuracao, digitar, enviar, proxima, URL_CONFIG } from '../../test/ag2';

const LIGADA = { ativa: true, ligada_em: '2026-12-01T10:00:00-03:00' };

describe('Agenda: textos da confirmação e do lembrete (AG5)', () => {
  it('mostra o padrão na prévia e o texto digitado, montado com o exemplo', async () => {
    const t = await abrir(configuracao({}, LIGADA), { etapa: 'ia' });
    expect(t.el.querySelector('[data-previa-confirmacao]')!.textContent).toContain('Pode confirmar respondendo *sim*?');
    expect(t.el.querySelector('[data-previa-lembrete]')!.textContent).toContain('Lembrete: seu horário de Limpeza de pele é hoje às 15:00. Até já!');
    digitar(t, '[data-texto-confirmacao]', 'Oi {nome}, {servico} {dia} às {hora}');
    await t.fixture.whenStable();
    t.fixture.detectChanges();
    expect(t.el.querySelector('[data-previa-confirmacao]')!.textContent).toContain(`Oi Ana, Limpeza de pele ${diaDeAmanha()} às 15:00`);
    expect(t.el.querySelector('#ag-texto-confirmacao-ajuda')!.textContent).toContain('caracteres restantes');
  });

  it('o texto sem {dia} mostra o erro no campo e o PUT não sai', async () => {
    const t = await abrir(configuracao({}, LIGADA), { etapa: 'ia' });
    digitar(t, '[data-texto-lembrete]', 'Lembrete às {hora}');
    await enviar(t);
    expect(t.el.textContent).toContain('O texto precisa ter {dia} e {hora}');
    t.http.expectNone((r) => r.method === 'PUT');
  });

  it('grava só o que mudou e mostra o 422 do servidor no campo', async () => {
    const t = await abrir(configuracao({}, LIGADA), { etapa: 'ia' });
    digitar(t, '[data-texto-confirmacao]', '  Oi {nome} {dia} {hora}  ');
    digitar(t, '[data-aviso-hora]', '09:15');
    await enviar(t);
    const req = await proxima(t, 'PUT', URL_CONFIG);
    expect(req.request.body.texto_confirmacao).toBe('Oi {nome} {dia} {hora}');
    expect(req.request.body.aviso_sem_confirmacao_hora).toBe('09:15');
    expect('texto_lembrete' in req.request.body).toBe(false);
    req.flush({ detail: [{ loc: ['body', 'texto_confirmacao'], msg: 'a chave {x} não existe' }] }, { status: 422, statusText: 'erro' });
    await t.fixture.whenStable();
    t.fixture.detectChanges();
    expect(t.el.textContent).toContain('a chave {x} não existe');
  });

  it('sem mexer nos campos novos o corpo não leva nenhum deles', async () => {
    const t = await abrir(configuracao({}, { ...LIGADA, texto_confirmacao: 'Oi {dia} {hora}', aviso_sem_confirmacao_hora: '08:30' }), { etapa: 'ia' });
    digitar(t, '#ag-antecedencia', '60', 'change');
    await enviar(t);
    const req = await proxima(t, 'PUT', URL_CONFIG);
    expect('texto_confirmacao' in req.request.body).toBe(false);
    expect('texto_lembrete' in req.request.body).toBe(false);
    expect('aviso_sem_confirmacao_hora' in req.request.body).toBe(false);
  });
});
