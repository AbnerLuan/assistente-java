// Spec I2: a diferença linha a linha entre duas versões de um texto (maior subsequência comum). Textos de até 20.000 caracteres: cabe com folga.
export interface LinhaDaDiferenca {
  tipo: 'igual' | 'tirou' | 'pos';
  texto: string;
}

export function diferencaDeTexto(antes: string, depois: string): LinhaDaDiferenca[] {
  const a = antes.split('\n');
  const b = depois.split('\n');
  const tabela: number[][] = Array.from({ length: a.length + 1 }, () => new Array<number>(b.length + 1).fill(0));
  for (let i = a.length - 1; i >= 0; i--) {
    for (let j = b.length - 1; j >= 0; j--) {
      tabela[i][j] = a[i] === b[j] ? tabela[i + 1][j + 1] + 1 : Math.max(tabela[i + 1][j], tabela[i][j + 1]);
    }
  }
  const saida: LinhaDaDiferenca[] = [];
  let i = 0;
  let j = 0;
  while (i < a.length && j < b.length) {
    if (a[i] === b[j]) {
      saida.push({ tipo: 'igual', texto: a[i] });
      i++;
      j++;
    } else if (tabela[i + 1][j] >= tabela[i][j + 1]) {
      saida.push({ tipo: 'tirou', texto: a[i++] });
    } else {
      saida.push({ tipo: 'pos', texto: b[j++] });
    }
  }
  while (i < a.length) saida.push({ tipo: 'tirou', texto: a[i++] });
  while (j < b.length) saida.push({ tipo: 'pos', texto: b[j++] });
  return saida;
}

// O trecho entre colchetes é texto que alguém ainda precisa escrever (a mesma regra do servidor).
export function trechosPendentes(...textos: string[]): string[] {
  return textos.flatMap((t) => t.match(/\[[^[\]]+\]/g) ?? []);
}
