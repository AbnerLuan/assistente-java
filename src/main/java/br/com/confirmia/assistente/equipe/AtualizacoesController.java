package br.com.confirmia.assistente.equipe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/**
 * Spec H (Atualizações): a lista do que mudou no sistema, lida do {@code novidades.md} que vai na imagem. Só a equipe (a sessão sem acesso a cliente; os demais recebem
 * {@code 403 "master"}). Entrada com formato quebrado fica de fora e vai para o log; a rota responde sempre.
 */
@RestController
@NoPerfilAtendimento
class AtualizacoesController {

	private final NovidadesDoSistema novidades;

	AtualizacoesController(NovidadesDoSistema novidades) {
		this.novidades = novidades;
	}

	@GetMapping("/api/equipe/atualizacoes")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> atualizacoes() {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("atualizacoes", novidades.entradas().entradas().stream().map(e -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("data", e.data().toString());
			item.put("titulo", e.titulo());
			item.put("para", e.para());
			item.put("linhas", e.linhas());
			item.put("o_que_fazer", e.oQueFazer());
			item.put("pr", e.pr());
			item.put("numero", e.numero());
			return (Map<String, Object>) item;
		}).toList());
		return saida;
	}
}
