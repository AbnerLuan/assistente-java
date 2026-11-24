package br.com.confirmia.assistente.base.rede;

import java.util.List;

/**
 * Resolve um nome de host nos IPs dele, em texto (um IP literal volta como ele mesmo). Separado para os testes trocarem o
 * DNS por uma tabela (o {@code _resolver} do rede_segura.py). Exceção ou lista vazia valem como "não resolve".
 */
public interface ResolvedorDeNomes {

	List<String> resolver(String host, int porta) throws Exception;
}
