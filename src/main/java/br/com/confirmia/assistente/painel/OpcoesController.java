package br.com.confirmia.assistente.painel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agentes.FerramentasDoPerfil;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.Perfil;

/** GET /api/opcoes (rotas.py:1057): modelos, ferramentas do perfil e tipos de destino do perfil. Livre. */
@RestController
class OpcoesController {

	private static final List<String> TIPOS_PESSOAL = List.of("AGENTE", "SERVICO");
	private static final List<String> TIPOS_ATENDIMENTO = List.of("MODULO");

	private final ClienteAnthropicModelos modelos;
	private final FerramentasDoPerfil ferramentas;
	private final Perfil perfil;

	OpcoesController(ClienteAnthropicModelos modelos, FerramentasDoPerfil ferramentas, Perfil perfil) {
		this.modelos = modelos;
		this.ferramentas = ferramentas;
		this.perfil = perfil;
	}

	@GetMapping("/api/opcoes")
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	OpcoesSaida opcoes() {
		return new OpcoesSaida(
				perfil.atendimento() ? br.com.confirmia.assistente.painel.ModeloComFerramentaForcada.filtrar(modelos.modelos()) : modelos.modelos(),
				ferramentas.nomes(), perfil.atendimento() ? TIPOS_ATENDIMENTO : TIPOS_PESSOAL);
	}
}
