// Spec C, C3 (D9): os rótulos das faixas de "conversas novas por dia" do formulário de ativação.
const ROTULOS: Record<string, string> = {
  menos_de_10: 'Menos de 10',
  '10_a_30': 'De 10 a 30',
  '31_a_100': 'De 31 a 100',
  mais_de_100: 'Mais de 100',
};

export function rotuloDaFaixa(faixa: string): string {
  return ROTULOS[faixa] ?? faixa;
}
