// Spec AG5, CAG5.9 no front: a conferência e a montagem do texto da confirmação e do lembrete seguem as regras do servidor.
import { conferirModelo, EXEMPLO_DA_CONFIRMACAO, EXEMPLO_DO_LEMBRETE, montarTexto } from './modelo-de-texto';

describe('Modelo de texto da confirmação e do lembrete (CAG5.9)', () => {
  it('o texto válido não tem erro', () => {
    expect(conferirModelo('  Oi {nome}! {servico} {dia} às {hora} com {profissional} ({negocio}).  ')).toBeNull();
  });

  it('falta de {dia} ou {hora}, chave desconhecida ou aberta e o tamanho são erros em português', () => {
    expect(conferirModelo('só {dia}')).toBe('o texto precisa ter {dia} e {hora}');
    expect(conferirModelo('{dia} {hora} {cpf}')).toContain('a chave {cpf} não existe');
    expect(conferirModelo('{dia} {hora} {nome')).toContain('sem fechar');
    expect(conferirModelo('{dia} {hora} }')).toContain('sem abrir');
    expect(conferirModelo('   ')).toContain('de 1 a 300');
    expect(conferirModelo('{dia}{hora}' + 'x'.repeat(290))).toContain('de 1 a 300');
    expect(conferirModelo('{dia}{hora}' + 'x'.repeat(289))).toBeNull();
  });

  it('a prévia monta o texto do cliente com o compromisso de exemplo e arruma o espaço', () => {
    expect(montarTexto('Oi, {nome}! {servico} {dia}, às {hora}.', 'confirmacao', EXEMPLO_DA_CONFIRMACAO)).toBe('Oi, Ana! Limpeza de pele amanhã, quinta, 12/12, às 15:00.');
    expect(montarTexto('{dia} {hora} {profissional} .', 'lembrete', { ...EXEMPLO_DO_LEMBRETE, profissional: '' })).toBe('hoje 15:00.');
  });

  it('em branco vale o texto padrão', () => {
    expect(montarTexto('', 'confirmacao', EXEMPLO_DA_CONFIRMACAO)).toContain('Pode confirmar respondendo *sim*?');
    expect(montarTexto('  ', 'lembrete', EXEMPLO_DO_LEMBRETE)).toBe('Lembrete: seu horário de Limpeza de pele é hoje às 15:00. Até já!');
  });
});
