// Lê as rotas dos dois painéis de src/app/app.routes.ts (e das abas do número) e devolve cada endereço que abre uma tela, com os parâmetros preenchidos.
// É um leitor de texto das rotas literais (não executa o código do app): rotas que o arquivo montar de outro jeito não entram, e o teste de cobertura avisa.
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

type Valor = string | Valor[] | { [chave: string]: Valor };

export interface RotaDoPainel {
  painel: 'cliente' | 'equipe';
  // Endereço com os parâmetros preenchidos (ex.: /cliente/conversas/1)
  url: string;
  // O modelo do arquivo (ex.: /cliente/conversas/:id)
  modelo: string;
  // Só abre no perfil PESSOAL (soPessoalGuard)
  soPessoal: boolean;
  // Só abre no "ver como" da equipe (soNoVerComoGuard)
  soVerComo: boolean;
}

function tokens(texto: string): string[] {
  const saida: string[] = [];
  let i = 0;
  while (i < texto.length) {
    const c = texto[i];
    if (/\s/.test(c)) i++;
    else if (c === '/' && texto[i + 1] === '/') while (i < texto.length && texto[i] !== '\n') i++;
    else if (c === '/' && texto[i + 1] === '*') i = texto.indexOf('*/', i + 2) + 2;
    else if (c === "'" || c === '"' || c === '`') {
      let j = i + 1;
      while (texto[j] !== c) j += texto[j] === '\\' ? 2 : 1;
      saida.push(`"${texto.slice(i + 1, j)}`);
      i = j + 1;
    } else if (/[A-Za-z_$]/.test(c)) {
      let j = i;
      while (j < texto.length && /[\w$]/.test(texto[j])) j++;
      saida.push(texto.slice(i, j));
      i = j;
    } else {
      saida.push(c);
      i++;
    }
  }
  return saida;
}

class Leitor {
  private p = 0;
  constructor(private readonly t: string[]) {}

  irPara(marca: string[]): void {
    for (let i = 0; i < this.t.length; i++) {
      if (marca.every((m, k) => this.t[i + k] === m)) {
        this.p = i + marca.length;
        return;
      }
    }
    throw new Error(`não achei ${marca.join(' ')}`);
  }

  valor(): Valor {
    const t = this.t[this.p];
    if (t === '[') {
      this.p++;
      const itens: Valor[] = [];
      while (this.t[this.p] !== ']') {
        itens.push(this.valor());
        if (this.t[this.p] === ',') this.p++;
      }
      this.p++;
      return itens;
    }
    if (t === '{') {
      this.p++;
      const objeto: Record<string, Valor> = {};
      while (this.t[this.p] !== '}') {
        const chave = this.t[this.p].replace(/^"/, '');
        this.p++;
        if (this.t[this.p] === ':') {
          this.p++;
          objeto[chave] = this.valor();
        } else objeto[chave] = '';
        if (this.t[this.p] === ',') this.p++;
      }
      this.p++;
      return objeto;
    }
    // Qualquer outra coisa (texto, identificador, função, chamada): anda até a vírgula ou o fecho do nível e guarda o texto
    const inicio = this.p;
    let fundo = 0;
    while (this.p < this.t.length) {
      const x = this.t[this.p];
      if (fundo === 0 && (x === ',' || x === '}' || x === ']')) break;
      if (x === '(' || x === '[' || x === '{') fundo++;
      if (x === ')' || x === ']' || x === '}') fundo--;
      this.p++;
    }
    return this.t.slice(inicio, this.p).join(' ');
  }
}

function lerLista(arquivo: string, ...marca: string[]): Valor[] {
  const leitor = new Leitor(tokens(readFileSync(arquivo, 'utf8')));
  leitor.irPara(marca);
  return leitor.valor() as Valor[];
}

const texto = (v: Valor | undefined): string | null =>
  typeof v === 'string' && v.startsWith('"') ? v.slice(1) : null;

function coletar(
  rotas: Valor[],
  pai: string,
  abas: Valor[],
  heranca: { soPessoal: boolean; soVerComo: boolean },
  saida: { modelo: string; soPessoal: boolean; soVerComo: boolean }[],
): void {
  for (const r of rotas as Record<string, Valor>[]) {
    const caminho = texto(r['path']);
    if (caminho === null || caminho === '**' || 'redirectTo' in r) continue;
    const modelo = [pai, caminho].filter(Boolean).join('/');
    const guardas = JSON.stringify(r['canActivate'] ?? '');
    const atual = {
      soPessoal: heranca.soPessoal || guardas.includes('soPessoalGuard'),
      soVerComo: heranca.soVerComo || guardas.includes('soNoVerComoGuard'),
    };
    if ('loadComponent' in r) saida.push({ modelo, ...atual });
    const filhas = r['children'];
    if (Array.isArray(filhas)) coletar(filhas, modelo, abas, atual, saida);
    else if (typeof filhas === 'string' && filhas.includes('ABAS_DO_NUMERO')) coletar(abas, modelo, abas, atual, saida);
  }
}

export function rotasDosPaineis(): RotaDoPainel[] {
  const src = resolve(__dirname, '../src/app');
  const abas = lerLista(resolve(src, 'numeros/numero/rotas-do-numero.ts'), 'ABAS_DO_NUMERO', ':', 'Routes', '=');
  const raiz = lerLista(resolve(src, 'app.routes.ts'), 'routes', ':', 'Routes', '=');
  const coletadas: { modelo: string; soPessoal: boolean; soVerComo: boolean; painel: 'cliente' | 'equipe' }[] = [];
  for (const topo of raiz as Record<string, Valor>[]) {
    const caminho = texto(topo['path']);
    const filhas = topo['children'];
    if (!Array.isArray(filhas)) continue;
    if (caminho === 'cliente') {
      const lista: { modelo: string; soPessoal: boolean; soVerComo: boolean }[] = [];
      coletar(filhas, '/cliente', abas, { soPessoal: false, soVerComo: false }, lista);
      lista.push({ modelo: '/cliente', soPessoal: false, soVerComo: false });
      coletadas.push(...lista.map((x) => ({ ...x, painel: 'cliente' as const })));
    } else if (caminho === '') {
      const lista: { modelo: string; soPessoal: boolean; soVerComo: boolean }[] = [];
      coletar(filhas, '', abas, { soPessoal: false, soVerComo: false }, lista);
      coletadas.push(...lista.map((x) => ({ ...x, painel: 'equipe' as const })));
    }
  }
  const vistos = new Set<string>();
  const saida: RotaDoPainel[] = [];
  for (const c of coletadas) {
    const modelo = c.modelo.startsWith('/') ? c.modelo : `/${c.modelo}`;
    if (vistos.has(`${c.painel}${modelo}`) || modelo === '/') continue;
    vistos.add(`${c.painel}${modelo}`);
    saida.push({
      painel: c.painel,
      modelo,
      url: modelo.replace(/:[A-Za-z]+/g, '1'),
      soPessoal: c.soPessoal,
      soVerComo: c.soVerComo,
    });
  }
  return saida;
}
