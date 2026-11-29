// Spec N, CAN.1 e CAN.5: o painel não fala "clínica" em texto visível (o termo genérico é "negócio"). Varre os fontes de
// frontend/src/app (menos *.spec.ts) e falha se "clínica" (com ou sem acento, em prosa) ou um e-mail de exemplo
// @...clinica voltar. Comentários de código não contam; nomes de código (nome_da_clinica, data-clinica) também não.
// Lido do disco em tempo de execução (o vitest roda em Node), como spec38-css.spec.ts.

// Exceções: arquivo (sufixo do caminho) -> por que "clínica" pode aparecer. Hoje não há nenhuma; os modelos de nicho e os
// termos moram no backend (src/main/resources/nichos e termos), fora do painel.
const EXCECOES: Record<string, string> = {};

// Com acento é sempre prosa. Sem acento só vale em maiúscula ("Clinica") ou em e-mail de exemplo: minúscula é identificador.
const COM_ACENTO = /clínicas?/i;
const SEM_ACENTO = /\bClinicas?\b|@[\w.-]*clinica|suaclinica/;

function semComentario(linha: string): string {
  const t = linha.trim();
  if (t.startsWith('//') || t.startsWith('*') || t.startsWith('/*')) return '';
  return linha.replace(/\/\*.*?\*\//g, '').replace(/\s\/\/\s.*$/, '');
}

export function violacoes(nome: string, fonte: string): string[] {
  const achados: string[] = [];
  fonte.split(/\r?\n/).forEach((linha, i) => {
    const l = semComentario(linha);
    if (COM_ACENTO.test(l) || SEM_ACENTO.test(l)) achados.push(`${nome}:${i + 1}: ${linha.trim()}`);
  });
  return achados;
}

async function fontes(): Promise<{ nome: string; texto: string }[]> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as {
    readFileSync(p: string, enc: string): string;
    readdirSync(p: string, o: { withFileTypes: true }): { name: string; isDirectory(): boolean }[];
    existsSync(p: string): boolean;
  };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string; join(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const raiz = [path.resolve(cwd, 'src/app'), path.resolve(cwd, 'frontend/src/app')].find((c) => fs.existsSync(c));
  if (!raiz) throw new Error(`src/app não encontrado a partir de ${cwd}`);
  const saida: { nome: string; texto: string }[] = [];
  const andar = (dir: string): void => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const caminho = path.join(dir, e.name);
      if (e.isDirectory()) andar(caminho);
      else if (/\.(ts|html|css)$/.test(e.name) && !e.name.endsWith('.spec.ts'))
        saida.push({ nome: caminho.replace(/\\/g, '/').split('/src/app/')[1], texto: fs.readFileSync(caminho, 'utf8') });
    }
  };
  andar(raiz);
  return saida;
}

describe('Spec N: o painel não diz "clínica" em texto visível', () => {
  it('CAN.1: nenhum fonte de frontend/src/app (fora os specs) tem "clínica" em template ou texto', async () => {
    const todos = await fontes();
    expect(todos.length).toBeGreaterThan(50);
    const achados = todos.filter((f) => !(f.nome in EXCECOES)).flatMap((f) => violacoes(f.nome, f.texto));
    expect(achados).toEqual([]);
  });

  it('CAN.5: o detector pega "clínica" em template, string e e-mail de exemplo, e ignora comentário e identificador', () => {
    expect(violacoes('a.ts', '<h2>A clínica no painel</h2>')).toHaveLength(1);
    expect(violacoes('a.ts', "const t = 'Nome da Clínica';")).toHaveLength(1);
    expect(violacoes('a.ts', "placeholder=\"voce@suaclinica.com.br\"")).toHaveLength(1);
    expect(violacoes('a.ts', "erro('nome@clinica.com.br')")).toHaveLength(1);
    expect(violacoes('a.ts', "const t = 'Clinicas';")).toHaveLength(1);
    expect(violacoes('a.ts', '// a dona da clínica lê isto')).toEqual([]);
    expect(violacoes('a.ts', ' * a clínica informou')).toEqual([]);
    expect(violacoes('a.ts', '<p data-clinica>{{ nomeDaClinica() }}</p>')).toEqual([]);
    expect(violacoes('a.ts', "nome_da_clinica: 'Nome do negócio'")).toEqual([]);
  });

  it('a lista de exceções traz o motivo de cada arquivo', () => {
    for (const [arquivo, motivo] of Object.entries(EXCECOES)) expect(motivo.length, arquivo).toBeGreaterThan(10);
  });
});
