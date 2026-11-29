package br.com.confirmia.assistente.cliente;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code GET/PUT /api/equipe/tema} (spec T2): a paleta do painel da equipe, uma só para a instalação (vale para toda a equipe). Fica na linha de {@code painel_do_cliente} do
 * cliente da instalação (o do contexto da sessão da equipe), na mesma coluna e com as mesmas três paletas da spec T. Só a sessão da equipe sem acesso a cliente
 * ({@code 403 "master"} aos demais, como as outras rotas da equipe); a escrita passa pela auditoria de sempre.
 */
@RestController
@NoPerfilAtendimento
class TemaDaEquipeController {

	private static final String ROTA = "/api/equipe/tema";
	private static final Set<String> CAMPOS = Set.of("tema");

	private final RepositorioDoPainel repositorio;

	TemaDaEquipeController(RepositorioDoPainel repositorio) {
		this.repositorio = repositorio;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> ler() {
		return resposta(repositorio.tema());
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> gravar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String tema = null;
		if (corpo != null) {
			var base = Pydantic.loc("body");
			var objeto = Pydantic.objeto(erros, base, corpo);
			if (objeto != null) {
				var no = objeto.get("tema");
				if (no == null) {
					Pydantic.faltando(erros, Pydantic.loc(base, "tema"));
				}
				else if (no.isString() && IdentidadeDoCliente.TEMAS.contains(no.asString())) {
					tema = no.asString();
				}
				else {
					erros.adicionar(Pydantic.loc(base, "tema"), "Input should be 'deu-retorno', 'deu-retorno-escuro' or 'otimiza'");
				}
				Pydantic.extraProibido(erros, base, objeto, CAMPOS);
			}
		}
		erros.lancarSeHouver();
		repositorio.gravarTema(java.util.Objects.requireNonNull(tema));
		return resposta(repositorio.tema());
	}

	private static Map<String, Object> resposta(String tema) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("tema", tema);
		return saida;
	}
}
