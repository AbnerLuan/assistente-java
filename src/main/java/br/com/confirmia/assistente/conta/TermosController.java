package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;

/** Os termos vigentes e o texto de cada versão (spec C, C1, D8). Públicos: quem ainda não tem conta precisa lê-los antes de aceitar. */
@RestController
@NoPerfilAtendimento
class TermosController {

	private static final MediaType MARKDOWN = MediaType.parseMediaType("text/markdown;charset=UTF-8");

	private final DocumentosVigentes termos;

	TermosController(DocumentosVigentes termos) {
		this.termos = termos;
	}

	@GetMapping("/api/conta/termos")
	@SoNoAtendimento
	@SemSessao
	List<Map<String, Object>> listar() {
		return termos.vigentes().stream().map(d -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("documento", d.codigo());
			item.put("titulo", d.titulo());
			item.put("versao", d.versao());
			item.put("sha256", d.sha256());
			item.put("exige_novo_aceite", d.exigeNovoAceite());
			return (Map<String, Object>) item;
		}).toList();
	}

	@GetMapping("/api/conta/termos/{documento}/{versao}")
	@SoNoAtendimento
	@SemSessao
	ResponseEntity<String> texto(@PathVariable("documento") String documento, @PathVariable("versao") String versao) {
		String texto = termos.texto(documento, versao).orElseThrow(() -> new ErroHttp(404, "Not Found"));
		return ResponseEntity.ok().contentType(MARKDOWN).body(texto);
	}
}
