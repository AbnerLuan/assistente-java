// Dados de exemplo (inventados) da conversa do painel do cliente.
const FRASES_DO_CONTATO = [
  'Oi, boa tarde! Vocês atendem aos sábados?',
  'Queria saber o valor da limpeza e se dá para marcar na semana que vem.',
  'Prefiro de manhã, depois das nove.',
  'Pode ser quinta-feira então. Preciso levar algum exame?',
  'Obrigada! Vou chegar uns dez minutos antes.',
];
const FRASES_DA_IA = [
  'Olá! Atendemos de segunda a sábado, das 8h às 18h.',
  'A limpeza custa R$ 180,00 e leva cerca de 40 minutos. Posso ver os horários livres para a semana que vem.',
  'Tenho quinta-feira às 9h30 e às 10h. Qual prefere?',
  'Não precisa de nenhum exame. Basta trazer um documento com foto.',
  'Combinado, quinta-feira às 9h30. Até lá!',
];

export interface MensagemDeExemplo {
  id: number;
  papel: 'user' | 'assistant' | 'atendente';
  tipo: 'texto' | 'audio';
  texto: string;
  autor_nome: string | null;
  criado_em: string;
}

// n mensagens em ordem cronológica, com ids a partir de idInicial, terminando 'agora'
export function mensagensDeExemplo(n: number, idInicial: number, agora = Date.now()): MensagemDeExemplo[] {
  return Array.from({ length: n }, (_, i) => {
    const doContato = i % 2 === 0;
    const frases = doContato ? FRASES_DO_CONTATO : FRASES_DA_IA;
    const ordem = Math.floor(i / 2);
    return {
      id: idInicial + i,
      papel: doContato ? 'user' : i % 6 === 1 ? 'atendente' : 'assistant',
      // De vez em quando um áudio transcrito: a bolha leva um texto só para leitor de tela (.otz-sr-only)
      tipo: i % 8 === 4 ? 'audio' : 'texto',
      texto: `${frases[ordem % frases.length]}${ordem % 4 === 3 ? ' Se puder, me confirme também o endereço da clínica e se há estacionamento por perto.' : ''}`,
      autor_nome: doContato ? null : i % 6 === 1 ? 'Marina' : null,
      criado_em: new Date(agora - (n - i) * 7 * 60_000).toISOString(),
    } as MensagemDeExemplo;
  });
}
