package br.com.confirmia.assistente.canal;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import br.com.confirmia.assistente.webhook.Transcritor;

/** O Transcritor de teste (@Primary, D11): devolve o texto configurado ou lança; grava os bytes recebidos. */
public class TranscritorDeTeste implements Transcritor {

	private final List<byte[]> recebidos = new CopyOnWriteArrayList<>();
	private volatile String texto = "transcrição sintética";
	private volatile RuntimeException erro;

	@Override
	public String transcrever(byte[] audio) {
		recebidos.add(audio);
		if (erro != null) {
			throw erro;
		}
		return texto;
	}

	public List<byte[]> recebidos() {
		return List.copyOf(recebidos);
	}

	public void devolver(String novoTexto) {
		texto = novoTexto;
		erro = null;
	}

	public void lancar(RuntimeException novoErro) {
		erro = novoErro;
	}

	public void zerar() {
		recebidos.clear();
		texto = "transcrição sintética";
		erro = null;
	}
}
