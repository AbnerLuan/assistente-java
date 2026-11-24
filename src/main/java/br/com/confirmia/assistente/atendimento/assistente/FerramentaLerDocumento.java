package br.com.confirmia.assistente.atendimento.assistente;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.ArgumentoInvalido;

/** {@code ler_documento}: um documento da documentação técnica, sem segredos e cortado em 80.000 pontos de código. */
final class FerramentaLerDocumento implements FerramentaDaAssistente {

	private final Map<String, Object> propriedades = new LinkedHashMap<>();
	private final PromptDaAssistente prompt;
	private final MascaraDaAssistente mascara;

	FerramentaLerDocumento(PromptDaAssistente prompt, MascaraDaAssistente mascara) {
		this.prompt = prompt;
		this.mascara = mascara;
		var nome = new LinkedHashMap<String, Object>();
		nome.put("type", "string");
		nome.put("enum", PromptDaAssistente.DOCUMENTOS);
		propriedades.put("nome", nome);
	}

	@Override
	public String nome() {
		return "ler_documento";
	}

	@Override
	public String descricao() {
		return "Um documento da documentação técnica.";
	}

	@Override
	public Map<String, Object> propriedades() {
		return propriedades;
	}

	@Override
	public List<String> obrigatorios() {
		return List.of("nome");
	}

	/** O corte de 80.000 só se vê aqui (o envelope corta a saída inteira em 60.000). */
	@Override
	public Object executar(Map<String, Object> args) {
		String nome = ArgumentosDaFerramenta.texto(args, "nome", 60);
		if (nome == null) {
			throw new ArgumentoInvalido("nome é obrigatório; use um de " + String.join(", ", PromptDaAssistente.DOCUMENTOS));
		}
		String texto = prompt.textoDoDocumento(nome);
		if (texto == null) {
			throw new ArgumentoInvalido("o documento não está disponível neste servidor");
		}
		texto = mascara.limparDocumento(texto);
		if (texto.codePointCount(0, texto.length()) > FerramentasDaAssistente.MAX_DOCUMENTO) {
			texto = MascaraDaAssistente.primeiros(texto, FerramentasDaAssistente.MAX_DOCUMENTO) + MascaraDaAssistente.MARCA_CORTE;
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("nome", nome);
		saida.put("conteudo", texto);
		return saida;
	}
}
