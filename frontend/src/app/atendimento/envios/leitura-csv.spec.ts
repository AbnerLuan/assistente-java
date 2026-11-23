// QA da spec 26 (painel), CA26.15: leitura da lista de telefones no navegador (colar e CSV).
// Cabeçalhos, separadores, BOM, arquivo grande demais, falha de leitura. Dados sintéticos.
import { ErroLeituraCsv, lerArquivoCsv, valoresDoCsv, valoresDoTexto } from './leitura-csv';
import { LIMITES_ENVIO } from './envios.service';

const T1 = '5511900000001';
const T2 = '5511900000002';
const T3 = '5511900000003';

describe('CA26.15 valoresDoTexto (área de colar)', () => {
  it('um por linha, vírgula, ponto e vírgula e tab, na ordem', () => {
    expect(valoresDoTexto(`${T1}\n${T2}`)).toEqual([T1, T2]);
    expect(valoresDoTexto(`${T1},${T2};${T3}`)).toEqual([T1, T2, T3]);
    expect(valoresDoTexto(`${T1}\t${T2}`)).toEqual([T1, T2]);
    expect(valoresDoTexto(`${T1}, ${T2}\r\n${T3}\r\n`)).toEqual([T1, T2, T3]);
  });

  it('vazio, só espaços e separadores soltos não geram valores', () => {
    expect(valoresDoTexto('')).toEqual([]);
    expect(valoresDoTexto('   \n\t ,; \r\n')).toEqual([]);
  });

  it('mantém o formato digitado (a normalização é do servidor) e tira só as pontas', () => {
    expect(valoresDoTexto('  (11) 90000-0001 \n+55 11 90000-0002')).toEqual(['(11) 90000-0001', '+55 11 90000-0002']);
  });

  it('repetidos continuam (quem deduplica é o servidor) e lixo vira valor', () => {
    expect(valoresDoTexto(`${T1}\n${T1}\nabc`)).toEqual([T1, T1, 'abc']);
  });

  it('unicode, emoji e caracteres de controle não quebram', () => {
    const v = valoresDoTexto('😀\n‮11​900000001\n\u0000');
    expect(v.length).toBeGreaterThanOrEqual(2);
  });

  it('um texto enorme é lido (o limite de 2000 é da tela e do servidor)', () => {
    const texto = Array.from({ length: 5000 }, (_, i) => `55119${String(i).padStart(8, '0')}`).join('\n');
    expect(valoresDoTexto(texto).length).toBe(5000);
  });
});

describe('CA26.15 valoresDoCsv', () => {
  it('pega a coluna do cabeçalho telefone, celular, whatsapp ou phone (qualquer caixa)', () => {
    for (const cab of ['telefone', 'Celular', 'WHATSAPP', 'Phone']) {
      expect(valoresDoCsv(`nome,${cab},cidade\nAna,${T1},X\nBia,${T2},Y`), cab).toEqual([T1, T2]);
    }
  });

  it('o cabeçalho pode estar em qualquer coluna e entre aspas', () => {
    expect(valoresDoCsv(`"nome";"Telefone"\n"Ana";"${T1}"`)).toEqual([T1]);
    expect(valoresDoCsv(`id,nome,telefone\n1,Ana,${T1}`)).toEqual([T1]);
  });

  it('separadores vírgula, ponto e vírgula e tab', () => {
    expect(valoresDoCsv(`nome,telefone\nAna,${T1}`)).toEqual([T1]);
    expect(valoresDoCsv(`nome;telefone\nAna;${T1}`)).toEqual([T1]);
    expect(valoresDoCsv(`nome\ttelefone\nAna\t${T1}`)).toEqual([T1]);
  });

  it('sem cabeçalho conhecido usa a primeira coluna e a primeira linha também é dado', () => {
    expect(valoresDoCsv(`${T1},Ana\n${T2},Bia`)).toEqual([T1, T2]);
    expect(valoresDoCsv(`${T1}\n${T2}\n${T3}`)).toEqual([T1, T2, T3]);
  });

  it('BOM no começo é aceito, com e sem aspas no cabeçalho', () => {
    expect(valoresDoCsv(`﻿telefone\n${T1}`)).toEqual([T1]);
    expect(valoresDoCsv(`﻿"telefone","nome"\n"${T1}","Ana"`)).toEqual([T1]);
    expect(valoresDoCsv(`﻿${T1}\n${T2}`)).toEqual([T1, T2]);
  });

  it('quebras CRLF, CR e LF, linhas em branco e células vazias', () => {
    expect(valoresDoCsv(`telefone\r\n${T1}\r\n\r\n${T2}\r\n`)).toEqual([T1, T2]);
    expect(valoresDoCsv(`telefone\r${T1}\r${T2}`)).toEqual([T1, T2]);
    expect(valoresDoCsv(`nome,telefone\nAna,\nBia,${T2}\nCaio`)).toEqual([T2]);
  });

  it('só o cabeçalho, vazio e só espaços dão lista vazia', () => {
    expect(valoresDoCsv('telefone')).toEqual([]);
    expect(valoresDoCsv('')).toEqual([]);
    expect(valoresDoCsv('  \n \n')).toEqual([]);
    expect(valoresDoCsv('﻿')).toEqual([]);
  });

  it('aspas duplicadas dentro da célula e espaços ao redor', () => {
    expect(valoresDoCsv(`telefone\n"  ${T1} "`)).toEqual([T1]);
  });

  it('linha com menos colunas que o cabeçalho não quebra', () => {
    expect(valoresDoCsv(`a,b,telefone\n1\n2,3,${T2}`)).toEqual([T2]);
  });

  it('cabeçalho que parece o de outra coluna não vira telefone ("fone" não vale)', () => {
    expect(valoresDoCsv(`fone,nome\n${T1},Ana`)).toEqual(['fone', T1]);
  });

  it('um arquivo de 5000 linhas é lido inteiro', () => {
    const corpo = Array.from({ length: 5000 }, (_, i) => `55119${String(i).padStart(8, '0')}`).join('\n');
    expect(valoresDoCsv(`telefone\n${corpo}`).length).toBe(5000);
  });
});

describe('CA26.15 lerArquivoCsv', () => {
  it('lê o arquivo escolhido', async () => {
    const f = new File([`telefone\n${T1}\n${T2}`], 'lista.csv', { type: 'text/csv' });
    expect(await lerArquivoCsv(f)).toEqual([T1, T2]);
  });

  it('o limite é 1 MB: exatamente 1 MB passa, 1 byte a mais recusa com a mensagem', async () => {
    expect(LIMITES_ENVIO.arquivoBytes).toBe(1024 * 1024);
    const exato = new File([`${T1}\n`.padEnd(LIMITES_ENVIO.arquivoBytes, ' ')], 'a.csv');
    expect(exato.size).toBe(LIMITES_ENVIO.arquivoBytes);
    expect((await lerArquivoCsv(exato))[0]).toBe(T1);
    const grande = new File([new Uint8Array(LIMITES_ENVIO.arquivoBytes + 1)], 'b.csv');
    await expect(lerArquivoCsv(grande)).rejects.toBeInstanceOf(ErroLeituraCsv);
    await expect(lerArquivoCsv(grande)).rejects.toThrow('O arquivo passa de 1 MB');
  });

  it('arquivo grande demais nem é lido', async () => {
    const grande = new File([new Uint8Array(LIMITES_ENVIO.arquivoBytes + 10)], 'c.csv');
    const ler = vi.spyOn(grande, 'text');
    await expect(lerArquivoCsv(grande)).rejects.toBeInstanceOf(ErroLeituraCsv);
    expect(ler).not.toHaveBeenCalled();
  });

  it('falha ao ler vira erro com texto para a tela', async () => {
    const f = new File(['x'], 'd.csv');
    vi.spyOn(f, 'text').mockRejectedValue(new Error('disco'));
    await expect(lerArquivoCsv(f)).rejects.toThrow('Não foi possível ler o arquivo.');
  });

  it('arquivo vazio dá lista vazia e BOM em arquivo de verdade é tirado', async () => {
    expect(await lerArquivoCsv(new File([''], 'e.csv'))).toEqual([]);
    expect(await lerArquivoCsv(new File([`﻿telefone\n${T3}`], 'f.csv'))).toEqual([T3]);
  });
});
