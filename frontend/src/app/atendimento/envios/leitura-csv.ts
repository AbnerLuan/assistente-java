// Spec 26: leitura da lista de telefones no navegador. Só os valores vão ao servidor (na prévia e na criação).
import { LIMITES_ENVIO } from './envios.service';

const CABECALHOS = ['telefone', 'celular', 'whatsapp', 'phone'];

export class ErroLeituraCsv extends Error {}

// Separa por quebra de linha, vírgula, ponto e vírgula ou tab: serve ao campo de colar.
export function valoresDoTexto(texto: string): string[] {
  return texto
    .split(/[\r\n,;\t]+/)
    .map((v) => v.trim())
    .filter((v) => v.length > 0);
}

function semAspas(valor: string): string {
  const v = valor.trim();
  return v.length >= 2 && v.startsWith('"') && v.endsWith('"') ? v.slice(1, -1).replace(/""/g, '"').trim() : v;
}

// O primeiro entre `,` `;` e tab que aparece na linha (a do cabeçalho ou, sem ele, a primeira).
function separador(linha: string): string {
  const achados = [',', ';', '\t'].map((s) => ({ s, i: linha.indexOf(s) })).filter((x) => x.i >= 0);
  if (!achados.length) return ',';
  return achados.reduce((a, b) => (b.i < a.i ? b : a)).s;
}

// Coluna `telefone`/`celular`/`whatsapp`/`phone` pelo cabeçalho; sem cabeçalho conhecido, a primeira
// coluna (e a primeira linha também é dado). BOM aceito.
export function valoresDoCsv(conteudo: string): string[] {
  const texto = conteudo.replace(/^﻿/, '');
  const linhas = texto.split(/\r\n|\n|\r/).filter((l) => l.trim().length > 0);
  if (!linhas.length) return [];
  const sep = separador(linhas[0]);
  const celulas = (linha: string) => linha.split(sep).map(semAspas);
  const coluna = celulas(linhas[0]).findIndex((c) => CABECALHOS.includes(c.toLowerCase()));
  const dados = coluna >= 0 ? linhas.slice(1) : linhas;
  const indice = coluna >= 0 ? coluna : 0;
  return dados.map((l) => celulas(l)[indice] ?? '').filter((v) => v.length > 0);
}

// Lê o arquivo escolhido (até 1 MB). O erro leva o texto para a tela.
export async function lerArquivoCsv(arquivo: File): Promise<string[]> {
  if (arquivo.size > LIMITES_ENVIO.arquivoBytes) {
    throw new ErroLeituraCsv('O arquivo passa de 1 MB. Divida a lista em arquivos menores.');
  }
  let conteudo: string;
  try {
    conteudo = await arquivo.text();
  } catch {
    throw new ErroLeituraCsv('Não foi possível ler o arquivo.');
  }
  return valoresDoCsv(conteudo);
}
