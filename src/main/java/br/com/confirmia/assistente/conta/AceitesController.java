package br.com.confirmia.assistente.conta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/** Os aceites do cliente (spec C, C1, D8): qualquer usuário vê os do cliente dele; só o responsável aceita. */
@RestController
@NoPerfilAtendimento
class AceitesController {

	private static final String ROTA = "/api/conta/aceites";
	private static final int LIMITE_DE_DOCUMENTOS = 20;
	private static final Set<String> CAMPOS = Set.of("documentos");
	private static final Set<String> CAMPOS_DO_ITEM = Set.of("documento", "versao");

	private final RegistroDeAceites aceites;
	private final ContaDoCliente conta;

	AceitesController(RegistroDeAceites aceites, ContaDoCliente conta) {
		this.aceites = aceites;
		this.conta = conta;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	List<Map<String, Object>> listar() {
		return aceites.doCliente().stream().map(a -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("documento", a.documento());
			item.put("versao", a.versao());
			item.put("aceito_em", a.aceitoEm());
			item.put("origem", a.origem());
			return (Map<String, Object>) item;
		}).toList();
	}

	@PostMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> aceitar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var pedidos = corpoJson == null ? null : lerPedidos(corpoJson, erros);
		erros.lancarSeHouver();
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		conta.aceitar(sessao.usuarioId(), Objects.requireNonNull(pedidos), requisicao.getRemoteAddr(), requisicao.getHeader("User-Agent"));
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
	}

	private static @Nullable List<ContaDoCliente.Pedido> lerPedidos(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		var locLista = Pydantic.loc(base, "documentos");
		var pedidos = new ArrayList<ContaDoCliente.Pedido>();
		JsonNode lista = obj.get("documentos");
		if (lista == null) {
			Pydantic.faltando(erros, locLista);
		}
		else if (!lista.isArray()) {
			erros.adicionar(locLista, "Input should be a valid list");
		}
		else if (lista.isEmpty() || lista.size() > LIMITE_DE_DOCUMENTOS) {
			erros.adicionar(locLista, lista.isEmpty() ? "List should have at least 1 item after validation, not 0"
					: "List should have at most " + LIMITE_DE_DOCUMENTOS + " items after validation, not " + lista.size());
		}
		else {
			for (int i = 0; i < lista.size(); i++) {
				var locItem = Pydantic.loc(locLista, i);
				JsonNode item = Pydantic.objeto(erros, locItem, lista.get(i));
				if (item == null) {
					continue;
				}
				@Nullable
				String documento = texto(item, "documento", locItem, erros, 60);
				@Nullable
				String versao = texto(item, "versao", locItem, erros, 30);
				Pydantic.extraProibido(erros, locItem, item, CAMPOS_DO_ITEM);
				if (documento != null && versao != null) {
					pedidos.add(new ContaDoCliente.Pedido(documento, versao));
				}
			}
		}
		Pydantic.extraProibido(erros, base, obj, CAMPOS);
		return erros.tamanho() > antes ? null : pedidos;
	}

	private static @Nullable String texto(JsonNode obj, String campo, List<Object> base, Erros erros, int maximo) {
		if (!obj.has(campo)) {
			Pydantic.faltando(erros, Pydantic.loc(base, campo));
			return null;
		}
		return Pydantic.texto(erros, Pydantic.loc(base, campo), obj.get(campo), true, 1, maximo, null);
	}
}
