// Conversor de markdown dos termos (spec U, U1, D5): só o que os documentos usam (títulos, parágrafos, listas, citação,
// linha, tabela, negrito, itálico, links). Devolve uma estrutura, nunca HTML: a tela a desenha com o template do Angular, então
// qualquer "<script>" ou "<b>" do texto aparece como texto. Link só se for caminho do app, https ou mailto.

export type Trecho =
  | { tipo: 'texto'; texto: string }
  | { tipo: 'negrito'; texto: string }
  | { tipo: 'italico'; texto: string }
  | { tipo: 'link'; texto: string; href: string; interno: boolean };

export type Bloco =
  | { tipo: 'titulo'; nivel: 1 | 2 | 3; trechos: Trecho[] }
  | { tipo: 'paragrafo'; trechos: Trecho[] }
  | { tipo: 'lista'; itens: Trecho[][] }
  | { tipo: 'citacao'; linhas: Trecho[][] }
  | { tipo: 'tabela'; cabecalho: Trecho[][]; linhas: Trecho[][][] }
  | { tipo: 'linha' };

// Uma linha de tabela do markdown: "| a | b |" vira ["a", "b"]; a separadora "|---|:--:|" não é célula
const SEPARADORA = /^\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?$/;
function celulas(linha: string): string[] {
  return linha
    .replace(/^\|/, '')
    .replace(/\|$/, '')
    .split('|')
    .map((c) => c.trim());
}

const LINK_SEGURO = /^(\/(?!\/)[\w\-./?=&#%]*|https:\/\/[^\s]+|mailto:[^\s]+)$/;

export function trechosDe(texto: string): Trecho[] {
  const saida: Trecho[] = [];
  // link, negrito (**), itálico (*); o que não casa fica como texto
  const re = /\[([^\]]+)\]\(([^)\s]+)\)|\*\*([^*]+)\*\*|\*([^*\s][^*]*)\*/g;
  let fim = 0;
  let m: RegExpExecArray | null;
  const texto_ = (t: string) => {
    if (t) saida.push({ tipo: 'texto', texto: t });
  };
  while ((m = re.exec(texto)) !== null) {
    texto_(texto.slice(fim, m.index));
    if (m[1] !== undefined) {
      if (LINK_SEGURO.test(m[2])) {
        saida.push({ tipo: 'link', texto: m[1], href: m[2], interno: m[2].startsWith('/') });
      } else {
        texto_(m[1]);
      }
    } else if (m[3] !== undefined) {
      saida.push({ tipo: 'negrito', texto: m[3] });
    } else {
      saida.push({ tipo: 'italico', texto: m[4] });
    }
    fim = m.index + m[0].length;
  }
  texto_(texto.slice(fim));
  return saida;
}

export function blocosDe(markdown: string): Bloco[] {
  const blocos: Bloco[] = [];
  const linhas = markdown.replace(/\r\n?/g, '\n').split('\n');
  let paragrafo: string[] = [];
  let lista: Trecho[][] | null = null;
  let citacao: Trecho[][] | null = null;
  let tabela: string[] | null = null;

  const fechar = () => {
    if (paragrafo.length)
      blocos.push({ tipo: 'paragrafo', trechos: trechosDe(paragrafo.join(' ')) });
    if (lista) blocos.push({ tipo: 'lista', itens: lista });
    if (citacao) blocos.push({ tipo: 'citacao', linhas: citacao });
    if (tabela) {
      // Só é tabela com o cabeçalho e a separadora; sem elas, as linhas voltam a ser texto
      if (tabela.length >= 2 && SEPARADORA.test(tabela[1])) {
        const larg = celulas(tabela[0]).length;
        const ajustar = (cs: string[]) =>
          Array.from({ length: larg }, (_, i) => trechosDe(cs[i] ?? ''));
        blocos.push({
          tipo: 'tabela',
          cabecalho: ajustar(celulas(tabela[0])),
          linhas: tabela.slice(2).map((l) => ajustar(celulas(l))),
        });
      } else {
        blocos.push({ tipo: 'paragrafo', trechos: trechosDe(tabela.join(' ')) });
      }
    }
    paragrafo = [];
    lista = null;
    citacao = null;
    tabela = null;
  };

  for (const bruta of linhas) {
    const linha = bruta.trim();
    let m: RegExpMatchArray | null;
    if (!linha) {
      fechar();
    } else if (linha.startsWith('|')) {
      if (!tabela) {
        fechar();
        tabela = [];
      }
      tabela.push(linha);
    } else if ((m = linha.match(/^(#{1,3})\s+(.*)$/))) {
      fechar();
      blocos.push({ tipo: 'titulo', nivel: m[1].length as 1 | 2 | 3, trechos: trechosDe(m[2]) });
    } else if (/^(-{3,}|\*{3,})$/.test(linha)) {
      fechar();
      blocos.push({ tipo: 'linha' });
    } else if ((m = linha.match(/^[-*]\s+(.*)$/))) {
      if (!lista) {
        fechar();
        lista = [];
      }
      lista.push(trechosDe(m[1]));
    } else if ((m = linha.match(/^>\s?(.*)$/))) {
      if (!citacao) {
        fechar();
        citacao = [];
      }
      citacao.push(trechosDe(m[1]));
    } else {
      if (lista || citacao || tabela) fechar();
      paragrafo.push(linha);
    }
  }
  fechar();
  return blocos;
}

// O arquivo abre com "# Título" e uma linha "Versão ... · data": viram o cabeçalho da tela; o resto é o texto.
// Quem já mostra o título (a leitura pública, o termo do painel) usa o que sobra em `blocos`.
export function separarCabecalho(markdown: string): {
  titulo: string | null;
  data: string | null;
  blocos: Bloco[];
} {
  const blocos = blocosDe(markdown);
  let titulo: string | null = null;
  let data: string | null = null;
  if (blocos[0]?.tipo === 'titulo' && blocos[0].nivel === 1) {
    titulo = blocos[0].trechos.map((t) => t.texto).join('');
    blocos.shift();
  }
  const meta = blocos[0];
  if (meta?.tipo === 'paragrafo') {
    const linha = meta.trechos.map((t) => t.texto).join('');
    if (/^Versão\s/.test(linha)) {
      data = linha.match(/\d{2}\/\d{2}\/\d{4}/)?.[0] ?? null;
      blocos.shift();
    }
  }
  return { titulo, data, blocos };
}
