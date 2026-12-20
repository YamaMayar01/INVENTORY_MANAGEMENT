async function request(path, data) {
    const options = data === undefined ? {} : {
        method: "POST",
        body: new URLSearchParams(data)
    };
    const response = await fetch("/api/" + path, options);
    const result = await response.json();
    if (!response.ok) {
        const error = new Error(result.error);
        error.status = response.status;
        throw error;
    }
    return result;
}
